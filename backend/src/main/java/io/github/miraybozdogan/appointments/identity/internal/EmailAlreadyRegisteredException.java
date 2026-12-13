package io.github.miraybozdogan.appointments.identity.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Two concurrent registrations can both pass the check; the unique index on lower(email)
 * then rejects the second one with 409 as well.
 */
@ResponseStatus(HttpStatus.CONFLICT)
class EmailAlreadyRegisteredException extends RuntimeException {

	EmailAlreadyRegisteredException() {
		super("An account with this email already exists");
	}

}
