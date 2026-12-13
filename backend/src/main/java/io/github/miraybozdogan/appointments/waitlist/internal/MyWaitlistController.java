package io.github.miraybozdogan.appointments.waitlist.internal;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in customer's own waitlist entries and offers, at every business. */
@RestController
@RequestMapping("/api/me")
class MyWaitlistController {

	private final WaitlistService waitlist;

	private final OfferService offers;

	MyWaitlistController(WaitlistService waitlist, OfferService offers) {
		this.waitlist = waitlist;
		this.offers = offers;
	}

	/** Newest first, cancelled and fulfilled ones included. */
	@GetMapping("/waitlist")
	List<WaitlistEntryView> waitlist() {
		return waitlist.listForCurrentUser();
	}

	/** Newest first, whatever their status. */
	@GetMapping("/offers")
	List<OfferView> offers() {
		return offers.listForCurrentUser();
	}

}
