package io.github.miraybozdogan.appointments.booking.internal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import io.github.miraybozdogan.appointments.booking.AppointmentCancelled;
import io.github.miraybozdogan.appointments.booking.AppointmentStatus;
import io.github.miraybozdogan.appointments.booking.AppointmentView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "appointment")
class Appointment {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(name = "business_id", updatable = false)
	private UUID businessId;

	@Column(name = "staff_id", updatable = false)
	private UUID staffId;

	@Column(name = "service_id", updatable = false)
	private UUID serviceId;

	@Column(name = "customer_id")
	private UUID customerId;

	@Column(name = "start_at", updatable = false)
	private Instant startAt;

	@Column(name = "end_at", updatable = false)
	private Instant endAt;

	@Enumerated(EnumType.STRING)
	private AppointmentStatus status;

	// Optimistic locking: two concurrent updates of the same row cannot both succeed.
	@Version
	private long version;

	@CreationTimestamp
	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	@Column(name = "cancelled_at")
	private Instant cancelledAt;

	protected Appointment() {
		// for JPA
	}

	static Appointment book(UUID businessId, UUID staffId, UUID serviceId, UUID customerId, Instant startAt,
			Instant endAt) {
		Appointment appointment = new Appointment();
		appointment.businessId = businessId;
		appointment.staffId = staffId;
		appointment.serviceId = serviceId;
		appointment.customerId = customerId;
		appointment.startAt = startAt;
		appointment.endAt = endAt;
		appointment.status = AppointmentStatus.BOOKED;
		return appointment;
	}

	/**
	 * A slot freed by this cancelled appointment, reserved for the waitlist. It has no
	 * customer until an offer for it is accepted.
	 */
	Appointment holdFreedSlot() {
		Appointment hold = new Appointment();
		hold.businessId = businessId;
		hold.staffId = staffId;
		hold.serviceId = serviceId;
		hold.startAt = startAt;
		hold.endAt = endAt;
		hold.status = AppointmentStatus.HELD;
		return hold;
	}

	boolean startsAfter(Instant instant) {
		return startAt.isAfter(instant);
	}

	void cancel(Instant now) {
		if (status != AppointmentStatus.BOOKED) {
			throw new AppointmentNotCancellableException(id, status);
		}
		status = AppointmentStatus.CANCELLED;
		cancelledAt = now;
	}

	void release() {
		requireHeld();
		status = AppointmentStatus.RELEASED;
	}

	void confirm(UUID customerId) {
		requireHeld();
		this.customerId = customerId;
		status = AppointmentStatus.BOOKED;
	}

	private void requireHeld() {
		if (status != AppointmentStatus.HELD) {
			throw new IllegalStateException("Appointment " + id + " is " + status + ", not HELD");
		}
	}

	AppointmentCancelled cancelledEvent(UUID holdId) {
		return new AppointmentCancelled(id, businessId, staffId, serviceId, startAt, endAt, holdId);
	}

	UUID customerId() {
		return customerId;
	}

	AppointmentView toView() {
		return new AppointmentView(id, businessId, staffId, serviceId, customerId, startAt, endAt, status);
	}

}
