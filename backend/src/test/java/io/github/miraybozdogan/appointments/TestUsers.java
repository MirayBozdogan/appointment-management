package io.github.miraybozdogan.appointments;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Creates user accounts straight in the database and signs access tokens for them. This is
 * faster than the register and login endpoints, which hash a password with BCrypt;
 * IdentityApiTests covers those.
 */
public final class TestUsers {

	private final JdbcClient jdbc;

	private final JwtEncoder encoder;

	public TestUsers(JdbcClient jdbc, JwtEncoder encoder) {
		this.jdbc = jdbc;
		this.encoder = encoder;
	}

	/** @return the {@code Authorization} header value for a new user */
	public String newUser() {
		return bearer(create());
	}

	/** @return the id of a new user, who cannot log in with a password */
	public UUID create() {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO users (id, email, password_hash, full_name) VALUES (?, ?, '{bcrypt}unused', 'Test')")
				.params(id, id + "@example.com")
				.update();
		return id;
	}

	/** @return the {@code Authorization} header value for a user, whether the account exists or not */
	public String bearer(UUID userId) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer("appointments")
				.subject(userId.toString())
				.issuedAt(now)
				.expiresAt(now.plus(1, ChronoUnit.HOURS))
				.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return "Bearer " + encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

}
