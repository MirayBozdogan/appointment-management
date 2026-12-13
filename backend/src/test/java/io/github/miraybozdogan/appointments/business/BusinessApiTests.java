package io.github.miraybozdogan.appointments.business;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import io.github.miraybozdogan.appointments.TestUsers;
import io.github.miraybozdogan.appointments.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class BusinessApiTests {

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JwtEncoder jwtEncoder;

	TestUsers users;

	UUID ownerId;

	String owner;

	@BeforeEach
	void signIn() {
		users = new TestUsers(jdbc, jwtEncoder);
		ownerId = users.create();
		owner = users.bearer(ownerId);
	}

	@Test
	void createsBusinessAndReturnsItById() {
		MvcTestResult created = create("""
				{"name": "Kuaför Ayşe", "slug": "kuafor-ayse", "timezone": "Europe/Istanbul"}
				""");

		assertThat(created).hasStatus(HttpStatus.CREATED);
		assertThat(created).bodyJson().extractingPath("$.offerTtlMinutes").isEqualTo(15);
		String location = created.getResponse().getHeader("Location");

		assertThat(mvc.get().uri(location))
				.hasStatusOk()
				.bodyJson()
				.extractingPath("$.timezone").isEqualTo("Europe/Istanbul");
	}

	@Test
	void rejectsDuplicateSlug() {
		String body = """
				{"name": "Studio One", "slug": "studio-one", "timezone": "Europe/Berlin"}
				""";
		assertThat(create(body)).hasStatus(HttpStatus.CREATED);

		assertThat(create(body)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void rejectsUnknownTimezone() {
		assertThat(create("""
				{"name": "Nowhere", "slug": "nowhere", "timezone": "Mars/Olympus"}
				""")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void rejectsInvalidSlug() {
		assertThat(create("""
				{"name": "Bad Slug", "slug": "Bad Slug!", "timezone": "Europe/Istanbul"}
				""")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void theCreatorBecomesTheOwner() {
		MvcTestResult created = create("""
				{"name": "Berber Can", "slug": "berber-can", "timezone": "Europe/Istanbul"}
				""");
		String location = created.getResponse().getHeader("Location");
		UUID businessId = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));

		assertThat(jdbc.sql("SELECT role FROM business_membership WHERE user_id = ? AND business_id = ?")
				.params(ownerId, businessId).query(String.class).single()).isEqualTo("OWNER");
	}

	@Test
	void creatingABusinessNeedsSignIn() {
		String body = """
				{"name": "Anonim", "slug": "anonim", "timezone": "Europe/Istanbul"}
				""";
		assertThat(mvc.post().uri("/api/businesses").contentType(MediaType.APPLICATION_JSON).content(body))
				.hasStatus(HttpStatus.UNAUTHORIZED);

		// A valid token whose account does not exist (any more) is rejected and leaves nothing behind.
		assertThat(mvc.post().uri("/api/businesses").header(HttpHeaders.AUTHORIZATION, users.bearer(UUID.randomUUID()))
				.contentType(MediaType.APPLICATION_JSON).content(body)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(create(body)).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void anyoneFindsABusinessBySlug() {
		assertThat(create("""
				{"name": "Stüdyo Mavi", "slug": "studyo-mavi", "timezone": "Europe/Istanbul"}
				""")).hasStatus(HttpStatus.CREATED);

		assertThat(mvc.get().uri("/api/businesses/by-slug/{slug}", "studyo-mavi")).hasStatusOk()
				.bodyJson().extractingPath("$.name").isEqualTo("Stüdyo Mavi");
		assertThat(mvc.get().uri("/api/businesses/by-slug/{slug}", "no-such-business"))
				.hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void ownersListTheirOwnBusinessesByName() {
		create("""
				{"name": "Zeta Berber", "slug": "zeta-berber", "timezone": "Europe/Istanbul"}
				""");
		create("""
				{"name": "Alfa Kuaför", "slug": "alfa-kuafor", "timezone": "Europe/Istanbul"}
				""");
		String stranger = users.newUser();
		assertThat(mvc.post().uri("/api/businesses").header(HttpHeaders.AUTHORIZATION, stranger)
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"name": "Başkasının", "slug": "baskasinin", "timezone": "Europe/Istanbul"}
						""")).hasStatus(HttpStatus.CREATED);

		assertThat(mvc.get().uri("/api/me/businesses").header(HttpHeaders.AUTHORIZATION, owner)).hasStatusOk()
				.bodyJson().extractingPath("$[*].name").asArray().containsExactly("Alfa Kuaför", "Zeta Berber");
		assertThat(mvc.get().uri("/api/me/businesses").header(HttpHeaders.AUTHORIZATION, users.newUser()))
				.hasStatusOk().bodyJson().extractingPath("$").asArray().isEmpty();
		assertThat(mvc.get().uri("/api/me/businesses")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void returnsNotFoundForUnknownId() {
		assertThat(mvc.get().uri("/api/businesses/00000000-0000-0000-0000-000000000000"))
				.hasStatus(HttpStatus.NOT_FOUND);
	}

	private MvcTestResult create(String json) {
		return mvc.post().uri("/api/businesses")
				.header(HttpHeaders.AUTHORIZATION, owner)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json)
				.exchange();
	}

}
