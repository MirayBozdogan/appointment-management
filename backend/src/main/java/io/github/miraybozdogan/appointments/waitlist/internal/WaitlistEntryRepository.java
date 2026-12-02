package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, UUID> {

	Optional<WaitlistEntry> findByIdAndBusinessId(UUID id, UUID businessId);

	boolean existsByBusinessIdAndCustomerIdAndServiceIdAndStatus(UUID businessId, UUID customerId, UUID serviceId,
			WaitlistEntryStatus status);

}
