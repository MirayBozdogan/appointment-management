package io.github.miraybozdogan.appointments.waitlist.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The request is well-formed but breaks a waitlist rule (window in the past, inactive service, ...).
 */
@ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
class WaitlistRejectedException extends RuntimeException {

	WaitlistRejectedException(String message) {
		super(message);
	}

}
