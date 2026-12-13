package io.github.miraybozdogan.appointments.booking.internal;

import java.time.Instant;
import java.util.UUID;

import io.github.miraybozdogan.appointments.booking.AppointmentStatus;
import io.github.miraybozdogan.appointments.identity.UserSummary;

/**
 * An appointment as the business's owner sees it in the day view.
 *
 * @param customer who booked it; null while the slot is held for the waitlist
 */
record BusinessAppointmentView(UUID id, UUID staffId, UUID serviceId, Instant startAt, Instant endAt,
		AppointmentStatus status, UserSummary customer) {
}
