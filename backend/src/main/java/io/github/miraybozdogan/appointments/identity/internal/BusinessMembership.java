package io.github.miraybozdogan.appointments.identity.internal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "business_membership")
class BusinessMembership {

	@EmbeddedId
	private MembershipId id;

	@Enumerated(EnumType.STRING)
	private MembershipRole role;

	@CreationTimestamp
	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	protected BusinessMembership() {
		// for JPA
	}

	BusinessMembership(UUID userId, UUID businessId, MembershipRole role) {
		this.id = new MembershipId(userId, businessId);
		this.role = role;
	}

}
