package io.github.miraybozdogan.appointments.identity.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface BusinessMembershipRepository extends JpaRepository<BusinessMembership, MembershipId> {

	boolean existsByIdAndRole(MembershipId id, MembershipRole role);

	@Query("select m.id.businessId from BusinessMembership m where m.id.userId = :userId and m.role = :role")
	List<UUID> findBusinessIds(UUID userId, MembershipRole role);

}
