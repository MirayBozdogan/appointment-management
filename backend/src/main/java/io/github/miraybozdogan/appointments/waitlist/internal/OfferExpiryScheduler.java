package io.github.miraybozdogan.appointments.waitlist.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the offer expiry of ADR 0003 every few seconds. Every run first reads the database, so
 * offers that expired while the application was down are handled by the first run after a
 * restart. Can be turned off with {@code appointments.offer-expiry.enabled=false}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "appointments.offer-expiry.enabled", matchIfMissing = true)
class OfferExpiryScheduler {

	private final OfferService offers;

	OfferExpiryScheduler(OfferService offers) {
		this.offers = offers;
	}

	@Scheduled(fixedDelayString = "${appointments.offer-expiry.interval:5s}")
	void expireOverdueOffers() {
		// One transaction per batch; a full batch means more may be waiting.
		int expired;
		do {
			expired = offers.expireOverdue();
		}
		while (expired == OfferService.EXPIRY_BATCH_SIZE);
	}

}
