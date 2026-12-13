package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.booking.AppointmentCancelled;
import io.github.miraybozdogan.appointments.booking.AppointmentStatus;
import io.github.miraybozdogan.appointments.booking.AppointmentView;
import io.github.miraybozdogan.appointments.booking.BookingApi;
import io.github.miraybozdogan.appointments.business.BusinessApi;
import io.github.miraybozdogan.appointments.identity.IdentityApi;
import io.github.miraybozdogan.appointments.waitlist.internal.OfferRepository.OverdueOffer;

@Service
@Transactional(readOnly = true)
class OfferService {

	/** How many overdue offers one transaction of the expiry job handles at most. */
	static final int EXPIRY_BATCH_SIZE = 50;

	private final OfferRepository offers;

	private final WaitlistEntryRepository entries;

	private final BookingApi booking;

	private final BusinessApi businesses;

	private final IdentityApi identity;

	private final Clock clock;

	OfferService(OfferRepository offers, WaitlistEntryRepository entries, BookingApi booking, BusinessApi businesses,
			IdentityApi identity, Clock clock) {
		this.offers = offers;
		this.entries = entries;
		this.booking = booking;
		this.businesses = businesses;
		this.identity = identity;
		this.clock = clock;
	}

	OfferView get(UUID businessId, UUID offerId) {
		Offer offer = find(businessId, offerId);
		return offer.toView(booking.get(businessId, offer.holdAppointmentId()));
	}

	/** Two queries for the offers and one for their slots, however many offers there are. */
	List<OfferView> listForCurrentUser() {
		List<UUID> entryIds = entries.findByCustomerIdOrderByCreatedAtDesc(identity.currentUserId()).stream()
				.map(entry -> entry.toView().id())
				.toList();
		if (entryIds.isEmpty()) {
			return List.of();
		}
		List<Offer> found = offers.findByWaitlistEntryIdInOrderByOfferedAtDesc(entryIds);
		Map<UUID, AppointmentView> slots = booking.getAll(found.stream().map(Offer::holdAppointmentId).toList())
				.stream()
				.collect(Collectors.toMap(AppointmentView::id, Function.identity()));
		return found.stream().map(offer -> offer.toView(slots.get(offer.holdAppointmentId()))).toList();
	}

	/**
	 * The customer takes the slot: the offer becomes ACCEPTED, the hold is booked for the
	 * customer and the waitlist entry is fulfilled, all in one transaction.
	 */
	@Transactional
	OfferView accept(UUID businessId, UUID offerId) {
		Offer offer = find(businessId, offerId);
		// Clears the persistence context, so the entry is loaded after it.
		answer(offerId, OfferStatus.ACCEPTED);

		WaitlistEntry entry = entries.findById(offer.waitlistEntryId()).orElseThrow();
		if (!entry.isActive()) {
			// For example, the customer left the waitlist after the offer was made. Throwing
			// rolls back the update above, so the offer stays PENDING until it expires.
			throw new OfferNotAnswerableException(offerId, "the waitlist entry is no longer active");
		}
		entry.fulfill();
		booking.confirmHold(businessId, offer.holdAppointmentId(), entry.customerId());
		return get(businessId, offerId);
	}

	/**
	 * The customer does not want the slot: it is offered to the next matching entry, or
	 * released if nobody is left.
	 */
	@Transactional
	OfferView decline(UUID businessId, UUID offerId) {
		Offer offer = find(businessId, offerId);
		answer(offerId, OfferStatus.DECLINED);

		offerNextOrRelease(businessId, offer.holdAppointmentId());
		return get(businessId, offerId);
	}

	/**
	 * Expires pending offers whose deadline has passed and offers each slot to the next
	 * matching entry, or releases it, in the same transaction (ADR 0003).
	 * @return the number of offers expired
	 */
	@Transactional
	int expireOverdue() {
		List<OverdueOffer> overdue = offers.lockOverdue(clock.instant(), EXPIRY_BATCH_SIZE);
		for (OverdueOffer offer : overdue) {
			offers.expire(offer.getOfferId());
			offerNextOrRelease(offer.getBusinessId(), offer.getHoldId());
		}
		return overdue.size();
	}

	/**
	 * Runs after the cancellation is committed, in its own transaction. If it fails, the event
	 * stays incomplete in the event publication table.
	 */
	@ApplicationModuleListener
	void on(AppointmentCancelled cancelled) {
		if (cancelled.holdId() != null) {
			offerNextOrRelease(cancelled.businessId(), cancelled.holdId());
		}
	}

	/**
	 * Offers the held slot to the next matching waitlist entry, or releases it when nobody
	 * matches or the slot is about to start.
	 */
	@Transactional
	void offerNextOrRelease(UUID businessId, UUID holdId) {
		AppointmentView hold = booking.get(businessId, holdId);
		// Already handled, for example when the event is delivered again.
		if (hold.status() != AppointmentStatus.HELD
				|| offers.existsByHoldAppointmentIdAndStatus(holdId, OfferStatus.PENDING)) {
			return;
		}

		Instant now = clock.instant();
		Optional<UUID> next = hold.startAt().isAfter(now)
				? entries.findNextCandidate(businessId, hold.serviceId(), hold.staffId(), hold.startAt(), hold.endAt(),
						holdId)
				: Optional.empty();
		if (next.isEmpty()) {
			booking.releaseHold(businessId, holdId);
			return;
		}

		Duration ttl = Duration.ofMinutes(businesses.get(businessId).offerTtlMinutes());
		// An offer cannot be accepted after the slot has started.
		Instant expiresAt = now.plus(ttl).isBefore(hold.startAt()) ? now.plus(ttl) : hold.startAt();
		offers.save(Offer.pending(next.get(), holdId, now, expiresAt));
	}

	private void answer(UUID offerId, OfferStatus status) {
		if (offers.answerIfPending(offerId, status, clock.instant()) == 0) {
			throw new OfferNotAnswerableException(offerId, "it was already answered or has expired");
		}
	}

	/** Only the customer it was made to sees an offer; for anyone else it does not exist. */
	private Offer find(UUID businessId, UUID offerId) {
		return offers.findByIdAndBusinessIdAndCustomerId(offerId, businessId, identity.currentUserId())
				.orElseThrow(() -> new OfferNotFoundException(offerId));
	}

}
