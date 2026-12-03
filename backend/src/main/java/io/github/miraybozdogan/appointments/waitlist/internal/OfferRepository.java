package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface OfferRepository extends JpaRepository<Offer, UUID> {

	// Offers have no business_id column; the business is the one of their waitlist entry.
	@Query("""
			select o from Offer o
			where o.id = :id
			  and exists (select 1 from WaitlistEntry e where e.id = o.waitlistEntryId and e.businessId = :businessId)""")
	Optional<Offer> findByIdAndBusinessId(UUID id, UUID businessId);

	/**
	 * Moves a pending offer that has not expired to {@code status}. This single conditional
	 * update is what decides a race with another answer or with the expiry job (ADR 0003).
	 * @return the number of updated rows: 1 if the transition happened, 0 otherwise
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Offer o set o.status = :status, o.respondedAt = :now
			where o.id = :id
			  and o.status = io.github.miraybozdogan.appointments.waitlist.internal.OfferStatus.PENDING
			  and o.expiresAt > :now""")
	int answerIfPending(UUID id, OfferStatus status, Instant now);

	boolean existsByHoldAppointmentIdAndStatus(UUID holdAppointmentId, OfferStatus status);

}
