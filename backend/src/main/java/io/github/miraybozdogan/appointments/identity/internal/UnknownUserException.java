package io.github.miraybozdogan.appointments.identity.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** A valid token for an account that does not exist (any more), for example after a database reset. */
@ResponseStatus(HttpStatus.UNAUTHORIZED)
class UnknownUserException extends RuntimeException {

	UnknownUserException() {
		super("The account of this token does not exist");
	}

}
