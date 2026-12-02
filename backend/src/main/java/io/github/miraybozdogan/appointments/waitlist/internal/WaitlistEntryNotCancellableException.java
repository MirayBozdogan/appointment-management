package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
class WaitlistEntryNotCancellableException extends RuntimeException {

	WaitlistEntryNotCancellableException(UUID entryId, WaitlistEntryStatus status) {
		super("Waitlist entry " + entryId + " cannot be cancelled in status " + status);
	}

}
