package io.github.miraybozdogan.appointments.waitlist.internal;

/**
 * See the offer state machine in docs/data-model.md.
 */
enum OfferStatus {

	/** Waiting for the customer's answer until expires_at. */
	PENDING,

	ACCEPTED,

	DECLINED,

	EXPIRED

}
