package io.github.miraybozdogan.appointments.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

import io.github.miraybozdogan.appointments.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class IdentityApiTests {

	static final String PASSWORD = "correct horse battery";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JwtEncoder jwtEncoder;

	@Test
	void registersLogsInAndReadsTheCurrentUser() {
		String email = uniqueEmail();
		MvcTestResult registered = register(email, PASSWORD);
		assertThat(registered).hasStatus(HttpStatus.CREATED);
		assertThat(registered).bodyJson().extractingPath("$.email").isEqualTo(email);
		assertThat(registered).bodyJson().doesNotHavePath("$.password");
		assertThat(registered).bodyJson().doesNotHavePath("$.passwordHash");

		MvcTestResult login = login(email, PASSWORD);
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().extractingPath("$.tokenType").isEqualTo("Bearer");
		assertThat(login).bodyJson().extractingPath("$.expiresIn").isEqualTo(3600);

		assertThat(me(token(login))).hasStatusOk()
				.bodyJson().extractingPath("$.id").isEqualTo(JsonPath.read(body(registered), "$.id"));
	}

	@Test
	void storesOnlyABcryptHashOfThePassword() {
		String email = uniqueEmail();
		register(email, PASSWORD);

		String hash = jdbc.sql("SELECT password_hash FROM users WHERE email = ?").param(email)
				.query(String.class).single();
		assertThat(hash).startsWith("{bcrypt}").doesNotContain(PASSWORD);
	}

	@Test
	void emailsIgnoreCaseAndAreUnique() {
		String email = uniqueEmail();
		assertThat(register(email.toUpperCase(), PASSWORD)).hasStatus(HttpStatus.CREATED)
				.bodyJson().extractingPath("$.email").isEqualTo(email);

		assertThat(register(email, PASSWORD)).hasStatus(HttpStatus.CONFLICT);
		assertThat(login(email.toUpperCase(), PASSWORD)).hasStatusOk();
	}

	@Test
	void wrongPasswordAndUnknownEmailGetTheSameAnswer() {
		String email = uniqueEmail();
		register(email, PASSWORD);

		MvcTestResult wrongPassword = login(email, "not the password");
		MvcTestResult unknownEmail = login(uniqueEmail(), PASSWORD);

		assertThat(wrongPassword).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(unknownEmail).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(body(wrongPassword)).isEqualTo(body(unknownEmail));
	}

	@Test
	void rejectsInvalidRegistrations() {
		assertThat(register(uniqueEmail(), "short")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(register("not-an-email", PASSWORD)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void currentUserNeedsAValidToken() {
		String email = uniqueEmail();
		UUID userId = UUID.fromString(JsonPath.read(body(register(email, PASSWORD)), "$.id"));
		Instant now = Instant.now();

		assertThat(mvc.get().uri("/api/me")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(me("not-a-token")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(me(sign(jwtEncoder, userId, "appointments", now.minus(2, ChronoUnit.HOURS))))
				.as("expired").hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(me(sign(jwtEncoder, userId, "someone-else", now))).as("other issuer")
				.hasStatus(HttpStatus.UNAUTHORIZED);
		JwtEncoder otherKey = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(
				"another-key-that-is-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
		assertThat(me(sign(otherKey, userId, "appointments", now))).as("signed with another key")
				.hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(me(sign(jwtEncoder, userId, "appointments", now))).hasStatusOk();
		assertThat(me(sign(jwtEncoder, UUID.randomUUID(), "appointments", now))).as("unknown account")
				.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void otherEndpointsStayOpenForNow() {
		assertThat(mvc.get().uri("/api/businesses/{id}", UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
	}

	private static String sign(JwtEncoder encoder, UUID userId, String issuer, Instant issuedAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(userId.toString())
				.issuedAt(issuedAt)
				.expiresAt(issuedAt.plus(1, ChronoUnit.HOURS))
				.build();
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
	}

	private MvcTestResult register(String email, String password) {
		return post("/api/auth/register", """
				{"email": "%s", "password": "%s", "fullName": "Ayşe Yılmaz"}
				""".formatted(email, password));
	}

	private MvcTestResult login(String email, String password) {
		return post("/api/auth/login", """
				{"email": "%s", "password": "%s"}
				""".formatted(email, password));
	}

	private MvcTestResult me(String token) {
		return mvc.get().uri("/api/me").header("Authorization", "Bearer " + token).exchange();
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

	private static String token(MvcTestResult login) {
		return JsonPath.read(body(login), "$.accessToken");
	}

	private static String body(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static String uniqueEmail() {
		return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
	}

}
