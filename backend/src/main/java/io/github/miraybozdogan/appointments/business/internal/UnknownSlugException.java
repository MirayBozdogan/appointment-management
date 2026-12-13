package io.github.miraybozdogan.appointments.business.internal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
class UnknownSlugException extends RuntimeException {

	UnknownSlugException(String slug) {
		super("No business has the slug '" + slug + "'");
	}

}
