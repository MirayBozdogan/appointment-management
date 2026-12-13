package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.business.BusinessApi;
import io.github.miraybozdogan.appointments.catalog.CatalogApi;
import io.github.miraybozdogan.appointments.catalog.ServiceView;
import io.github.miraybozdogan.appointments.identity.IdentityApi;
import io.github.miraybozdogan.appointments.staff.StaffApi;
import io.github.miraybozdogan.appointments.staff.StaffView;

@Service
@Transactional(readOnly = true)
class WaitlistService {

	private final WaitlistEntryRepository entries;

	private final BusinessApi businesses;

	private final CatalogApi catalog;

	private final StaffApi staff;

	private final IdentityApi identity;

	private final Clock clock;

	WaitlistService(WaitlistEntryRepository entries, BusinessApi businesses, CatalogApi catalog, StaffApi staff,
			IdentityApi identity, Clock clock) {
		this.entries = entries;
		this.businesses = businesses;
		this.catalog = catalog;
		this.staff = staff;
		this.identity = identity;
		this.clock = clock;
	}

	WaitlistEntryView get(UUID businessId, UUID entryId) {
		return find(businessId, entryId).toView();
	}

	List<WaitlistEntryView> listForCurrentUser() {
		return entries.findByCustomerIdOrderByCreatedAtDesc(identity.currentUserId()).stream()
				.map(WaitlistEntry::toView)
				.toList();
	}

	/** Puts the signed-in user on the waitlist. */
	@Transactional
	WaitlistEntryView join(UUID businessId, JoinWaitlistRequest request) {
		UUID customerId = identity.currentUserId();
		businesses.get(businessId);
		ServiceView service = catalog.get(businessId, request.serviceId());
		if (!service.active()) {
			throw new WaitlistRejectedException("Service is not active");
		}
		if (request.preferredStaffId() != null) {
			StaffView member = staff.get(businessId, request.preferredStaffId());
			if (!member.active() || !member.serviceIds().contains(service.id())) {
				throw new WaitlistRejectedException("Preferred staff member does not perform this service");
			}
		}

		Instant from = request.desiredFrom().toInstant();
		Instant to = request.desiredTo().toInstant();
		if (!from.isBefore(to)) {
			throw new WaitlistRejectedException("The desired window must end after it starts");
		}
		if (!to.isAfter(clock.instant())) {
			throw new WaitlistRejectedException("The desired window must end in the future");
		}

		if (entries.existsByBusinessIdAndCustomerIdAndServiceIdAndStatus(businessId, customerId, service.id(),
				WaitlistEntryStatus.ACTIVE)) {
			throw new AlreadyOnWaitlistException();
		}
		WaitlistEntry entry = WaitlistEntry.join(businessId, customerId, service.id(),
				request.preferredStaffId(), from, to);
		// Flush now: created_at is only filled in when the row is inserted.
		return entries.saveAndFlush(entry).toView();
	}

	@Transactional
	WaitlistEntryView cancel(UUID businessId, UUID entryId) {
		WaitlistEntry entry = find(businessId, entryId);
		entry.cancel(clock.instant());
		return entry.toView();
	}

	/** Only its customer sees an entry; for anyone else it does not exist. */
	private WaitlistEntry find(UUID businessId, UUID entryId) {
		return entries.findByIdAndBusinessIdAndCustomerId(entryId, businessId, identity.currentUserId())
				.orElseThrow(() -> new WaitlistEntryNotFoundException(entryId));
	}

}
