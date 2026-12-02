package io.github.miraybozdogan.appointments.waitlist.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The customer already has an active entry for this service. Two concurrent requests can both
 * pass the check; the partial unique index then rejects the second one with 409 as well.
 */
@ResponseStatus(HttpStatus.CONFLICT)
class AlreadyOnWaitlistException extends RuntimeException {

	AlreadyOnWaitlistException() {
		super("Customer is already on the waitlist for this service");
	}

}
