package io.github.miraybozdogan.appointments.waitlist.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface OfferRepository extends JpaRepository<Offer, UUID> {

	// Offers have no business_id or customer_id column; both are the ones of their waitlist entry.
	@Query("""
			select o from Offer o
			where o.id = :id
			  and exists (select 1 from WaitlistEntry e
			              where e.id = o.waitlistEntryId and e.businessId = :businessId and e.customerId = :customerId)""")
	Optional<Offer> findByIdAndBusinessIdAndCustomerId(UUID id, UUID businessId, UUID customerId);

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

	List<Offer> findByWaitlistEntryIdInOrderByOfferedAtDesc(Collection<UUID> waitlistEntryIds);

	/**
	 * Locks up to {@code limit} pending offers whose deadline has passed, earliest deadline
	 * first. SKIP LOCKED leaves an offer that another transaction already holds (an accept in
	 * progress, or the job on another instance) to that transaction instead of waiting for it.
	 */
	@Query(nativeQuery = true, value = """
			SELECT o.id AS offerId, o.hold_appointment_id AS holdId, e.business_id AS businessId
			FROM offer o JOIN waitlist_entry e ON e.id = o.waitlist_entry_id
			WHERE o.status = 'PENDING' AND o.expires_at <= :now
			ORDER BY o.expires_at
			LIMIT :limit
			FOR UPDATE OF o SKIP LOCKED""")
	List<OverdueOffer> lockOverdue(Instant now, int limit);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Offer o set o.status = io.github.miraybozdogan.appointments.waitlist.internal.OfferStatus.EXPIRED
			where o.id = :id
			  and o.status = io.github.miraybozdogan.appointments.waitlist.internal.OfferStatus.PENDING""")
	int expire(UUID id);

	interface OverdueOffer {

		UUID getOfferId();

		UUID getHoldId();

		UUID getBusinessId();

	}

}
