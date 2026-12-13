package io.github.miraybozdogan.appointments.booking.internal;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.miraybozdogan.appointments.booking.AppointmentView;

/** The signed-in customer's own appointments, at every business. */
@RestController
@RequestMapping("/api/me/appointments")
class MyAppointmentsController {

	private final BookingService booking;

	MyAppointmentsController(BookingService booking) {
		this.booking = booking;
	}

	/** Newest first, cancelled ones included. */
	@GetMapping
	List<AppointmentView> list() {
		return booking.listForCurrentUser();
	}

}
