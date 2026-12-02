package io.github.miraybozdogan.appointments.waitlist.internal;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/businesses/{businessId}/waitlist")
class WaitlistController {

	private final WaitlistService waitlist;

	WaitlistController(WaitlistService waitlist) {
		this.waitlist = waitlist;
	}

	@PostMapping
	ResponseEntity<WaitlistEntryView> join(@PathVariable UUID businessId,
			@Valid @RequestBody JoinWaitlistRequest request) {
		WaitlistEntryView created = waitlist.join(businessId, request);
		URI location = URI.create("/api/businesses/" + businessId + "/waitlist/" + created.id());
		return ResponseEntity.created(location).body(created);
	}

	@GetMapping("/{entryId}")
	WaitlistEntryView get(@PathVariable UUID businessId, @PathVariable UUID entryId) {
		return waitlist.get(businessId, entryId);
	}

	// A state transition, not a deletion: the row stays for history.
	@PostMapping("/{entryId}/cancel")
	WaitlistEntryView cancel(@PathVariable UUID businessId, @PathVariable UUID entryId) {
		return waitlist.cancel(businessId, entryId);
	}

}
