package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
class OfferNotFoundException extends RuntimeException {

	OfferNotFoundException(UUID offerId) {
		super("Offer " + offerId + " not found");
	}

}
