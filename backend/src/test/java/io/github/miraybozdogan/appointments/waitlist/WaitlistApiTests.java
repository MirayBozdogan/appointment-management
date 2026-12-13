package io.github.miraybozdogan.appointments.waitlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneId;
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
class WaitlistApiTests {

	static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	/** A window tomorrow afternoon. */
	static final OffsetDateTime FROM = OffsetDateTime.now(ISTANBUL).plusDays(1).withHour(13).withMinute(0)
			.withSecond(0).withNano(0);

	static final OffsetDateTime TO = FROM.plusHours(4);

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JwtEncoder jwtEncoder;

	/** Owns the businesses that the tests create. */
	String owner;

	String businessId;

	String serviceId;

	String staffId;

	String customerId;

	@BeforeEach
	void setUp() {
		owner = new TestUsers(jdbc, jwtEncoder).newUser();
		String slug = "waitlist-" + UUID.randomUUID().toString().substring(0, 8);
		businessId = id(post("/api/businesses", """
				{"name": "Test", "slug": "%s", "timezone": "Europe/Istanbul"}
				""".formatted(slug)));
		serviceId = id(post("/api/businesses/" + businessId + "/services", """
				{"name": "Saç kesimi", "durationMinutes": 30, "priceCents": 50000}
				"""));
		staffId = id(post("/api/businesses/" + businessId + "/staff", """
				{"displayName": "Ayşe"}
				"""));
		assertThat(mvc.put().uri("/api/businesses/{b}/staff/{s}/services", businessId, staffId)
				.header(HttpHeaders.AUTHORIZATION, owner)
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"serviceIds": ["%s"]}
						""".formatted(serviceId))).hasStatusOk();
		customerId = UUID.randomUUID().toString();
	}

	@Test
	void joinsTheWaitlistAsActive() {
		MvcTestResult result = join(serviceId, staffId, FROM, TO);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
		assertThat(result).bodyJson().extractingPath("$.desiredFrom").isEqualTo(FROM.toInstant().toString());
		assertThat(result).bodyJson().extractingPath("$.createdAt").isNotNull();
		assertThat(mvc.get().uri("/api/businesses/{b}/waitlist/{e}", businessId, id(result))).hasStatusOk();
	}

	@Test
	void preferredStaffMemberIsOptional() {
		assertThat(join(serviceId, null, FROM, TO)).hasStatus(HttpStatus.CREATED)
				.bodyJson().extractingPath("$.preferredStaffId").isNull();
	}

	@Test
	void rejectsPreferredStaffMemberWhoDoesNotPerformTheService() {
		String otherStaffId = id(post("/api/businesses/" + businessId + "/staff", """
				{"displayName": "Mehmet"}
				"""));

		assertThat(join(serviceId, otherStaffId, FROM, TO)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsInvertedOrPastWindow() {
		assertThat(join(serviceId, null, TO, FROM)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(join(serviceId, null, FROM.minusDays(3), TO.minusDays(3)))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void allowsOneActiveEntryPerServiceUntilItIsCancelled() {
		String entryId = id(join(serviceId, null, FROM, TO));

		assertThat(join(serviceId, null, FROM, TO)).hasStatus(HttpStatus.CONFLICT);

		assertThat(cancel(entryId)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
		assertThat(join(serviceId, null, FROM, TO)).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void cancellingTwiceIsAConflict() {
		String entryId = id(join(serviceId, null, FROM, TO));

		assertThat(cancel(entryId)).hasStatusOk();
		assertThat(cancel(entryId)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void doesNotExposeEntriesOfAnotherBusiness() {
		String entryId = id(join(serviceId, null, FROM, TO));
		String otherBusinessId = id(post("/api/businesses", """
				{"name": "Other", "slug": "other-%s", "timezone": "Europe/Istanbul"}
				""".formatted(UUID.randomUUID().toString().substring(0, 8))));

		assertThat(mvc.get().uri("/api/businesses/{b}/waitlist/{e}", otherBusinessId, entryId))
				.hasStatus(HttpStatus.NOT_FOUND);
	}

	private MvcTestResult join(String serviceId, String preferredStaffId, OffsetDateTime from, OffsetDateTime to) {
		String staff = preferredStaffId == null ? "null" : "\"" + preferredStaffId + "\"";
		return post("/api/businesses/" + businessId + "/waitlist", """
				{"customerId": "%s", "serviceId": "%s", "preferredStaffId": %s,
				 "desiredFrom": "%s", "desiredTo": "%s"}
				""".formatted(customerId, serviceId, staff, from, to));
	}

	private MvcTestResult cancel(String entryId) {
		return mvc.post().uri("/api/businesses/{b}/waitlist/{e}/cancel", businessId, entryId).exchange();
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).header(HttpHeaders.AUTHORIZATION, owner)
				.contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

	private static String id(MvcTestResult result) {
		String location = result.getResponse().getHeader("Location");
		return location.substring(location.lastIndexOf('/') + 1);
	}

}
