package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A held slot offered to one waitlist entry for a limited time. Transitions out of
 * {@code PENDING} are conditional updates, not entity changes (ADR 0003), so there is no
 * version column.
 */
@Entity
@Table(name = "offer")
class Offer {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(name = "waitlist_entry_id", updatable = false)
	private UUID waitlistEntryId;

	@Column(name = "hold_appointment_id", updatable = false)
	private UUID holdAppointmentId;

	@Enumerated(EnumType.STRING)
	private OfferStatus status;

	@Column(name = "offered_at", updatable = false)
	private Instant offeredAt;

	@Column(name = "expires_at", updatable = false)
	private Instant expiresAt;

	@Column(name = "responded_at")
	private Instant respondedAt;

	protected Offer() {
		// for JPA
	}

	static Offer pending(UUID waitlistEntryId, UUID holdAppointmentId, Instant offeredAt, Instant expiresAt) {
		Offer offer = new Offer();
		offer.waitlistEntryId = waitlistEntryId;
		offer.holdAppointmentId = holdAppointmentId;
		offer.offeredAt = offeredAt;
		offer.expiresAt = expiresAt;
		offer.status = OfferStatus.PENDING;
		return offer;
	}

	OfferView toView() {
		return new OfferView(id, waitlistEntryId, holdAppointmentId, status, offeredAt, expiresAt, respondedAt);
	}

}
