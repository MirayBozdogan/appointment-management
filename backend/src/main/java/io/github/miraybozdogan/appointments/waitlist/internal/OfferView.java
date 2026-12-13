package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.UUID;

/**
 * An offer together with the slot it offers. The customer cannot read the held appointment
 * itself (it belongs to no customer yet), so the slot is part of the offer.
 */
record OfferView(UUID id, UUID businessId, UUID waitlistEntryId, UUID holdAppointmentId, UUID serviceId,
		UUID staffId, Instant startAt, Instant endAt, OfferStatus status, Instant offeredAt, Instant expiresAt,
		Instant respondedAt) {
}
