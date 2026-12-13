package io.github.miraybozdogan.appointments.identity.internal;

import org.springframework.data.jpa.repository.JpaRepository;

interface BusinessMembershipRepository extends JpaRepository<BusinessMembership, MembershipId> {

	boolean existsByIdAndRole(MembershipId id, MembershipRole role);

}
