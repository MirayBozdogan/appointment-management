package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/businesses/{businessId}/offers")
class OfferController {

	private final OfferService offers;

	OfferController(OfferService offers) {
		this.offers = offers;
	}

	@GetMapping("/{offerId}")
	OfferView get(@PathVariable UUID businessId, @PathVariable UUID offerId) {
		return offers.get(businessId, offerId);
	}

	@PostMapping("/{offerId}/accept")
	OfferView accept(@PathVariable UUID businessId, @PathVariable UUID offerId) {
		return offers.accept(businessId, offerId);
	}

	@PostMapping("/{offerId}/decline")
	OfferView decline(@PathVariable UUID businessId, @PathVariable UUID offerId) {
		return offers.decline(businessId, offerId);
	}

}
