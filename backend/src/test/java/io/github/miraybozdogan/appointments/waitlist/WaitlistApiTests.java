package io.github.miraybozdogan.appointments.waitlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import io.github.miraybozdogan.appointments.TestApi;
import io.github.miraybozdogan.appointments.TestApi.Business;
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

	TestApi api;

	Business business;

	String serviceId;

	String staffId;

	/** The {@code Authorization} header value of the customer who joins. */
	String customer;

	@BeforeEach
	void setUp() {
		api = new TestApi(mvc, jdbc, jwtEncoder);
		business = api.business("Europe/Istanbul");
		serviceId = api.service(business, "Saç kesimi", 30);
		staffId = api.staff(business, "Ayşe", serviceId);
		customer = api.users().newUser();
	}

	@Test
	void joinsTheWaitlistAsActive() {
		MvcTestResult result = join(customer, staffId, FROM, TO);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
		assertThat(result).bodyJson().extractingPath("$.desiredFrom").isEqualTo(FROM.toInstant().toString());
		assertThat(result).bodyJson().extractingPath("$.createdAt").isNotNull();
		assertThat(get(customer, TestApi.id(result))).hasStatusOk();
	}

	@Test
	void preferredStaffMemberIsOptional() {
		assertThat(join(customer, null, FROM, TO)).hasStatus(HttpStatus.CREATED)
				.bodyJson().extractingPath("$.preferredStaffId").isNull();
	}

	@Test
	void rejectsPreferredStaffMemberWhoDoesNotPerformTheService() {
		String otherStaffId = api.staff(business, "Mehmet");

		assertThat(join(customer, otherStaffId, FROM, TO)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsInvertedOrPastWindow() {
		assertThat(join(customer, null, TO, FROM)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(join(customer, null, FROM.minusDays(3), TO.minusDays(3)))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void allowsOneActiveEntryPerCustomerAndServiceUntilItIsCancelled() {
		String entryId = TestApi.id(join(customer, null, FROM, TO));

		assertThat(join(customer, null, FROM, TO)).hasStatus(HttpStatus.CONFLICT);
		assertThat(join(api.users().newUser(), null, FROM, TO)).as("another customer")
				.hasStatus(HttpStatus.CREATED);

		assertThat(cancel(customer, entryId)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
		assertThat(join(customer, null, FROM, TO)).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void cancellingTwiceIsAConflict() {
		String entryId = TestApi.id(join(customer, null, FROM, TO));

		assertThat(cancel(customer, entryId)).hasStatusOk();
		assertThat(cancel(customer, entryId)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void onlyTheCustomerSeesAndCancelsTheirEntry() {
		String entryId = TestApi.id(join(customer, null, FROM, TO));

		// For another customer, and for the business's owner too, the entry does not exist.
		for (String other : new String[] { api.users().newUser(), business.owner() }) {
			assertThat(get(other, entryId)).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(cancel(other, entryId)).hasStatus(HttpStatus.NOT_FOUND);
		}
		assertThat(get(null, entryId)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(cancel(null, entryId)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(join(null, null, FROM, TO)).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(get(customer, entryId)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
	}

	@Test
	void listsTheSignedInCustomersOwnEntriesNewestFirst() {
		String first = TestApi.id(join(customer, null, FROM, TO));
		assertThat(cancel(customer, first)).hasStatusOk();
		String second = TestApi.id(join(customer, staffId, FROM, TO));
		assertThat(join(api.users().newUser(), null, FROM, TO)).hasStatus(HttpStatus.CREATED);

		MvcTestResult mine = api.get(customer, "/api/me/waitlist");
		assertThat(mine).hasStatusOk().bodyJson().extractingPath("$[*].id").asArray()
				.containsExactly(second, first);
		assertThat(mine).bodyJson().extractingPath("$[*].status").asArray().containsExactly("ACTIVE", "CANCELLED");

		assertThat(api.get(null, "/api/me/waitlist")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void doesNotExposeEntriesOfAnotherBusiness() {
		String entryId = TestApi.id(join(customer, null, FROM, TO));
		Business other = api.business("Europe/Istanbul");

		assertThat(api.get(customer, "/api/businesses/{b}/waitlist/{e}", other.id(), entryId))
				.hasStatus(HttpStatus.NOT_FOUND);
	}

	private MvcTestResult join(String token, String preferredStaffId, OffsetDateTime from, OffsetDateTime to) {
		String staff = preferredStaffId == null ? "null" : "\"" + preferredStaffId + "\"";
		return api.send(HttpMethod.POST, token, "/api/businesses/{b}/waitlist", """
				{"serviceId": "%s", "preferredStaffId": %s, "desiredFrom": "%s", "desiredTo": "%s"}
				""".formatted(serviceId, staff, from, to), business.id());
	}

	private MvcTestResult get(String token, String entryId) {
		return api.get(token, "/api/businesses/{b}/waitlist/{e}", business.id(), entryId);
	}

	private MvcTestResult cancel(String token, String entryId) {
		return api.send(HttpMethod.POST, token, "/api/businesses/{b}/waitlist/{e}/cancel", null, business.id(),
				entryId);
	}

}
