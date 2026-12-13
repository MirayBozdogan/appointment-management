package io.github.miraybozdogan.appointments.business.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface BusinessRepository extends JpaRepository<Business, UUID> {

	boolean existsBySlug(String slug);

	Optional<Business> findBySlug(String slug);

	List<Business> findByIdInOrderByName(Collection<UUID> ids);

}
