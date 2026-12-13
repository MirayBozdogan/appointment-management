package io.github.miraybozdogan.appointments.identity.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface UserRepository extends JpaRepository<User, UUID> {

	/** @param email already in lower case */
	Optional<User> findByEmail(String email);

	/** @param email already in lower case */
	boolean existsByEmail(String email);

}
