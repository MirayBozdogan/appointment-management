package io.github.miraybozdogan.appointments.booking;

import java.time.Instant;
import java.util.UUID;

/**
 * Published when a booked appointment is cancelled.
 *
 * @param holdId the {@code HELD} appointment that now reserves the freed slot, or {@code null}
 * when the slot had already started and nothing was held
 */
public record AppointmentCancelled(UUID appointmentId, UUID businessId, UUID staffId, UUID serviceId,
		Instant startAt, Instant endAt, UUID holdId) {
}
