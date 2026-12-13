package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, UUID> {

	Optional<WaitlistEntry> findByIdAndBusinessIdAndCustomerId(UUID id, UUID businessId, UUID customerId);

	List<WaitlistEntry> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

	boolean existsByBusinessIdAndCustomerIdAndServiceIdAndStatus(UUID businessId, UUID customerId, UUID serviceId,
			WaitlistEntryStatus status);

	/**
	 * The matching rule in docs/data-model.md: the oldest active entry for the same service
	 * whose preferred staff member (if any) is the hold's, whose window contains the slot, and
	 * that has not been offered this hold yet.
	 */
	@Query(nativeQuery = true, value = """
			SELECT e.id FROM waitlist_entry e
			WHERE e.business_id = :businessId
			  AND e.service_id = :serviceId
			  AND e.status = 'ACTIVE'
			  AND (e.preferred_staff_id IS NULL OR e.preferred_staff_id = :staffId)
			  AND e.desired_window @> tstzrange(:startAt, :endAt, '[)')
			  AND NOT EXISTS (SELECT 1 FROM offer o
			                  WHERE o.hold_appointment_id = :holdId AND o.waitlist_entry_id = e.id)
			ORDER BY e.created_at, e.id
			LIMIT 1""")
	Optional<UUID> findNextCandidate(UUID businessId, UUID serviceId, UUID staffId, Instant startAt, Instant endAt,
			UUID holdId);

}
