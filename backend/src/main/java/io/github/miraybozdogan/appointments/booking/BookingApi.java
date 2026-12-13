package io.github.miraybozdogan.appointments.booking;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Public API of the booking module, used by other modules.
 */
public interface BookingApi {

	/** Appointments start on a 15-minute grid in the business's local time. */
	int SLOT_STEP_MINUTES = 15;

	/**
	 * Active (booked or held) appointments of a staff member that overlap the time range
	 * from {@code from} (inclusive) to {@code to} (exclusive), ordered by start time.
	 */
	List<AppointmentView> activeAppointments(UUID businessId, UUID staffId, Instant from, Instant to);

	/**
	 * @throws AppointmentNotFoundException if the business has no appointment with this id
	 */
	AppointmentView get(UUID businessId, UUID appointmentId);

	/**
	 * The appointments with these ids, at any business, in no particular order. Ids that do
	 * not exist are left out.
	 */
	List<AppointmentView> getAll(Collection<UUID> appointmentIds);

	/**
	 * Releases a held slot that no waitlist entry took, so it can be booked again.
	 * @throws AppointmentNotFoundException if the business has no appointment with this id
	 * @throws IllegalStateException if the appointment is not held
	 */
	void releaseHold(UUID businessId, UUID holdId);

	/**
	 * Books a held slot for the customer whose waitlist offer for it was accepted.
	 * @throws AppointmentNotFoundException if the business has no appointment with this id
	 * @throws IllegalStateException if the appointment is not held
	 */
	void confirmHold(UUID businessId, UUID holdId, UUID customerId);

}
