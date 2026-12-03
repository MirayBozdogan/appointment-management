package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.booking.AppointmentCancelled;
import io.github.miraybozdogan.appointments.booking.AppointmentStatus;
import io.github.miraybozdogan.appointments.booking.AppointmentView;
import io.github.miraybozdogan.appointments.booking.BookingApi;
import io.github.miraybozdogan.appointments.business.BusinessApi;

@Service
class OfferService {

	private final OfferRepository offers;

	private final WaitlistEntryRepository entries;

	private final BookingApi booking;

	private final BusinessApi businesses;

	private final Clock clock;

	OfferService(OfferRepository offers, WaitlistEntryRepository entries, BookingApi booking, BusinessApi businesses,
			Clock clock) {
		this.offers = offers;
		this.entries = entries;
		this.booking = booking;
		this.businesses = businesses;
		this.clock = clock;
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

}
