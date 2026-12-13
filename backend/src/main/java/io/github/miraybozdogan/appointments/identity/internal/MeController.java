package io.github.miraybozdogan.appointments.identity.internal;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user. Requires a valid access token (see SecurityConfiguration). */
@RestController
@RequestMapping("/api/me")
class MeController {

	private final AccountService accounts;

	MeController(AccountService accounts) {
		this.accounts = accounts;
	}

	@GetMapping
	UserView me(@AuthenticationPrincipal Jwt token) {
		return accounts.get(UUID.fromString(token.getSubject()));
	}

}
