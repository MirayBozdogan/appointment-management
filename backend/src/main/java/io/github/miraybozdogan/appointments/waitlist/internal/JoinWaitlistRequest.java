package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * @param customerId       temporary: will be taken from the authenticated user once
 *                         authentication exists, and removed from the request
 * @param preferredStaffId optional; {@code null} means any staff member who performs the service
 * @param desiredFrom      start of the window the customer can come in, with an offset
 * @param desiredTo        end of that window; a freed appointment must fit completely inside it
 */
record JoinWaitlistRequest(
		@NotNull UUID customerId,
		@NotNull UUID serviceId,
		UUID preferredStaffId,
		@NotNull OffsetDateTime desiredFrom,
		@NotNull OffsetDateTime desiredTo) {
}
