package io.github.miraybozdogan.appointments.identity.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The same answer for an unknown email and a wrong password, so that login does not reveal
 * which email addresses have an account.
 */
@ResponseStatus(HttpStatus.UNAUTHORIZED)
class InvalidCredentialsException extends RuntimeException {

	InvalidCredentialsException() {
		super("Invalid email or password");
	}

}
