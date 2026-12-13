package io.github.miraybozdogan.appointments.identity.internal;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class AccountService {

	private final UserRepository users;

	private final PasswordEncoder passwords;

	private final TokenService tokens;

	/**
	 * Checked against when the email is unknown, so that a login for an unknown email takes
	 * as long as one with a wrong password and the timing does not reveal which emails exist.
	 */
	private final String unknownUserHash;

	AccountService(UserRepository users, PasswordEncoder passwords, TokenService tokens) {
		this.users = users;
		this.passwords = passwords;
		this.tokens = tokens;
		this.unknownUserHash = passwords.encode(UUID.randomUUID().toString());
	}

	@Transactional
	UserView register(RegisterRequest request) {
		String email = normalize(request.email());
		if (users.existsByEmail(email)) {
			throw new EmailAlreadyRegisteredException();
		}
		String phone = request.phone() == null || request.phone().isBlank() ? null : request.phone().trim();
		User user = new User(email, passwords.encode(request.password()), request.fullName().trim(), phone);
		return users.saveAndFlush(user).toView();
	}

	TokenResponse login(LoginRequest request) {
		Optional<User> user = users.findByEmail(normalize(request.email()));
		boolean passwordMatches = passwords.matches(request.password(),
				user.map(User::passwordHash).orElse(unknownUserHash));
		if (user.isEmpty() || !passwordMatches) {
			throw new InvalidCredentialsException();
		}
		return tokens.issue(user.get().id());
	}

	UserView get(UUID userId) {
		return users.findById(userId).map(User::toView).orElseThrow(UnknownUserException::new);
	}

	private static String normalize(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}

}
