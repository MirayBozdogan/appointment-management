package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface OfferRepository extends JpaRepository<Offer, UUID> {

	boolean existsByHoldAppointmentIdAndStatus(UUID holdAppointmentId, OfferStatus status);

}
