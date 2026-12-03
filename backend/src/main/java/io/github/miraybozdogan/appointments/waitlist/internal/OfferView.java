package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.UUID;

record OfferView(UUID id, UUID waitlistEntryId, UUID holdAppointmentId, OfferStatus status, Instant offeredAt,
		Instant expiresAt, Instant respondedAt) {
}
