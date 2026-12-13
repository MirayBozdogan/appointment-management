package io.github.miraybozdogan.appointments.business.internal;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.miraybozdogan.appointments.business.BusinessView;

/** The businesses the signed-in user owns. */
@RestController
@RequestMapping("/api/me/businesses")
class MyBusinessesController {

	private final BusinessService service;

	MyBusinessesController(BusinessService service) {
		this.service = service;
	}

	/** Ordered by name. */
	@GetMapping
	List<BusinessView> list() {
		return service.listOwnedByCurrentUser();
	}

}
