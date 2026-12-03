package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The offer was already answered or has expired, or its waitlist entry is no longer active.
 */
@ResponseStatus(HttpStatus.CONFLICT)
class OfferNotAnswerableException extends RuntimeException {

	OfferNotAnswerableException(UUID offerId, String reason) {
		super("Offer " + offerId + " cannot be answered: " + reason);
	}

}
