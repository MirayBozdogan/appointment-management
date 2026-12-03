package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "waitlist_entry")
class WaitlistEntry {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(name = "business_id", updatable = false)
	private UUID businessId;

	@Column(name = "customer_id", updatable = false)
	private UUID customerId;

	@Column(name = "service_id", updatable = false)
	private UUID serviceId;

	@Column(name = "preferred_staff_id", updatable = false)
	private UUID preferredStaffId;

	@Column(name = "desired_from", updatable = false)
	private Instant desiredFrom;

	@Column(name = "desired_to", updatable = false)
	private Instant desiredTo;

	@Enumerated(EnumType.STRING)
	private WaitlistEntryStatus status;

	@Version
	private long version;

	@CreationTimestamp
	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	@Column(name = "cancelled_at")
	private Instant cancelledAt;

	protected WaitlistEntry() {
		// for JPA
	}

	static WaitlistEntry join(UUID businessId, UUID customerId, UUID serviceId, UUID preferredStaffId,
			Instant desiredFrom, Instant desiredTo) {
		WaitlistEntry entry = new WaitlistEntry();
		entry.businessId = businessId;
		entry.customerId = customerId;
		entry.serviceId = serviceId;
		entry.preferredStaffId = preferredStaffId;
		entry.desiredFrom = desiredFrom;
		entry.desiredTo = desiredTo;
		entry.status = WaitlistEntryStatus.ACTIVE;
		return entry;
	}

	void cancel(Instant now) {
		if (status != WaitlistEntryStatus.ACTIVE) {
			throw new WaitlistEntryNotCancellableException(id, status);
		}
		status = WaitlistEntryStatus.CANCELLED;
		cancelledAt = now;
	}

	boolean isActive() {
		return status == WaitlistEntryStatus.ACTIVE;
	}

	/** One of its offers was accepted. */
	void fulfill() {
		if (status != WaitlistEntryStatus.ACTIVE) {
			throw new IllegalStateException("Waitlist entry " + id + " is " + status + ", not ACTIVE");
		}
		status = WaitlistEntryStatus.FULFILLED;
	}

	UUID customerId() {
		return customerId;
	}

	WaitlistEntryView toView() {
		return new WaitlistEntryView(id, businessId, customerId, serviceId, preferredStaffId, desiredFrom, desiredTo,
				status, createdAt);
	}

}
