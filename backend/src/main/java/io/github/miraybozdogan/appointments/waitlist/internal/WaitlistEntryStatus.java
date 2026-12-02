package io.github.miraybozdogan.appointments.waitlist.internal;

/**
 * See the waitlist entry state machine in docs/data-model.md.
 */
enum WaitlistEntryStatus {

	/** Waiting for a matching slot. */
	ACTIVE,

	/** One of its offers was accepted. */
	FULFILLED,

	/** The customer left the waitlist. */
	CANCELLED

}
