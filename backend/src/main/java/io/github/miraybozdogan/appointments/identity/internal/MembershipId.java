package io.github.miraybozdogan.appointments.identity.internal;

import java.io.Serializable;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
record MembershipId(@Column(name = "user_id") UUID userId, @Column(name = "business_id") UUID businessId)
		implements Serializable {
}
