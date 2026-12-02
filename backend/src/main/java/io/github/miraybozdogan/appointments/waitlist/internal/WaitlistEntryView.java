package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.UUID;

record WaitlistEntryView(UUID id, UUID businessId, UUID customerId, UUID serviceId, UUID preferredStaffId,
		Instant desiredFrom, Instant desiredTo, WaitlistEntryStatus status, Instant createdAt) {
}
