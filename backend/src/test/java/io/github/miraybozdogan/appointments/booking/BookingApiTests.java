package io.github.miraybozdogan.appointments.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import io.github.miraybozdogan.appointments.TestApi;
import io.github.miraybozdogan.appointments.TestApi.Business;
import io.github.miraybozdogan.appointments.TestcontainersConfiguration;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class BookingApiTests {

	static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	/** A day one week ahead; staff work 09:00-18:00 every day, so the weekday does not matter. */
	static final LocalDate DAY = LocalDate.now(ISTANBUL).plusDays(7);

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	ApplicationEvents events;

	@Autowired
	JwtEncoder jwtEncoder;

	TestApi api;

	Business business;

	String serviceId;

	String staffId;

	UUID customerId;

	/** The {@code Authorization} header value of the customer who books. */
	String customer;

	@BeforeEach
	void setUp() {
		api = new TestApi(mvc, jdbc, jwtEncoder);
		business = api.business("Europe/Istanbul");
		serviceId = api.service(business, "Saç kesimi", 30);
		staffId = api.staff(business, "Ayşe", serviceId);
		api.workingHours(business, staffId, TestApi.everyDay("09:00", "18:00"));
		customerId = api.users().create();
		customer = api.users().bearer(customerId);
	}

	@Test
	void booksAppointmentInsideWorkingHoursForTheSignedInCustomer() {
		MvcTestResult result = book(at("10:00"));

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("BOOKED");
		assertThat(result).bodyJson().extractingPath("$.customerId").isEqualTo(customerId.toString());
		assertThat(result).bodyJson().extractingPath("$.endAt")
				.isEqualTo(at("10:30").toInstant().toString());
	}

	@Test
	void rejectsOverlappingAppointmentButAllowsBackToBack() {
		assertThat(book(at("10:00"))).hasStatus(HttpStatus.CREATED);

		assertThat(book(at("10:15"))).hasStatus(HttpStatus.CONFLICT);
		assertThat(book(at("10:30"))).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void rejectsAppointmentEndingAfterWorkingHours() {
		assertThat(book(at("17:45"))).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsStartOffTheFifteenMinuteGrid() {
		assertThat(book(at("10:05"))).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsAppointmentInThePast() {
		OffsetDateTime yesterday = DAY.minusDays(8).atTime(LocalTime.parse("10:00")).atZone(ISTANBUL)
				.toOffsetDateTime();
		assertThat(book(yesterday)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsStaffWhoDoesNotPerformTheService() {
		String otherServiceId = api.service(business, "Boya", 60);

		assertThat(api.send(HttpMethod.POST, customer, "/api/businesses/{b}/appointments", """
				{"staffId": "%s", "serviceId": "%s", "startAt": "%s"}
				""".formatted(staffId, otherServiceId, at("10:00")), business.id()))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void cancellingHoldsTheSlotForTheWaitlistAndCannotBeRepeated() {
		String appointmentId = TestApi.id(book(at("11:00")));

		assertThat(cancel(customer, appointmentId)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");

		AppointmentCancelled cancelled = events.stream(AppointmentCancelled.class).findFirst().orElseThrow();
		assertThat(cancelled.appointmentId()).hasToString(appointmentId);
		assertThat(cancelled.startAt()).isEqualTo(at("11:00").toInstant());
		// The waitlist may already have released the hold (nobody is waiting here), so only
		// the slot is checked. WaitlistOfferTests covers what happens to the hold next. A hold
		// belongs to no customer, so only the owner can see it.
		assertThat(get(business.owner(), cancelled.holdId().toString())).hasStatusOk()
				.bodyJson().extractingPath("$.startAt").isEqualTo(at("11:00").toInstant().toString());
		assertThat(cancel(customer, appointmentId)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void cancellingAnAppointmentThatAlreadyStartedHoldsNothing() {
		// The API refuses past bookings, so the row is inserted directly.
		UUID appointmentId = UUID.randomUUID();
		OffsetDateTime start = OffsetDateTime.now(ISTANBUL).minusHours(1);
		jdbc.sql("""
				INSERT INTO appointment (id, business_id, staff_id, service_id, customer_id, start_at, end_at, status)
				VALUES (?, ?::uuid, ?::uuid, ?::uuid, ?, ?, ?, 'BOOKED')""")
				.params(appointmentId, business.id(), staffId, serviceId, customerId, start, start.plusMinutes(30))
				.update();

		assertThat(cancel(customer, appointmentId.toString())).hasStatusOk();

		AppointmentCancelled cancelled = events.stream(AppointmentCancelled.class).findFirst().orElseThrow();
		assertThat(cancelled.holdId()).isNull();
		assertThat(jdbc.sql("SELECT count(*) FROM appointment WHERE staff_id = ?::uuid AND status = 'HELD'")
				.param(staffId).query(Integer.class).single()).isZero();
	}

	@Test
	void onlyTheCustomerAndTheOwnerSeeAndCancelTheAppointment() {
		String appointmentId = TestApi.id(book(at("12:00")));
		String otherCustomer = api.users().newUser();

		// For anyone else the appointment does not exist.
		assertThat(get(otherCustomer, appointmentId)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(cancel(otherCustomer, appointmentId)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(null, appointmentId)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(cancel(null, appointmentId)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(bookAs(null, at("13:00"))).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(get(customer, appointmentId)).hasStatusOk();
		assertThat(get(business.owner(), appointmentId)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("BOOKED");
		assertThat(cancel(business.owner(), appointmentId)).as("the owner cancels for the customer")
				.hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
	}

	@Test
	void listsTheSignedInCustomersOwnAppointmentsNewestFirst() {
		String morning = TestApi.id(book(at("10:00")));
		book(at("12:00"));
		assertThat(bookAs(api.users().newUser(), at("14:00"))).hasStatus(HttpStatus.CREATED);
		assertThat(cancel(customer, morning)).hasStatusOk();

		MvcTestResult mine = api.get(customer, "/api/me/appointments");
		assertThat(mine).hasStatusOk().bodyJson().extractingPath("$[*].startAt").asArray()
				.containsExactly(at("12:00").toInstant().toString(), at("10:00").toInstant().toString());
		assertThat(mine).bodyJson().extractingPath("$[*].status").asArray().containsExactly("BOOKED", "CANCELLED");

		assertThat(api.get(api.users().newUser(), "/api/me/appointments")).hasStatusOk()
				.bodyJson().extractingPath("$").asArray().isEmpty();
		assertThat(api.get(null, "/api/me/appointments")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void theOwnerSeesTheDayWithTheCustomersWhoBooked() {
		book(at("12:00"));
		String morning = TestApi.id(book(at("10:00")));
		assertThat(bookAs(customer, at("10:00").plusDays(1))).as("the next day")
				.hasStatus(HttpStatus.CREATED);
		String otherStaffId = api.staff(business, "Mehmet", serviceId);
		api.workingHours(business, otherStaffId, TestApi.everyDay("09:00", "18:00"));
		assertThat(api.send(HttpMethod.POST, customer, "/api/businesses/{b}/appointments", """
				{"staffId": "%s", "serviceId": "%s", "startAt": "%s"}
				""".formatted(otherStaffId, serviceId, at("09:00")), business.id())).hasStatus(HttpStatus.CREATED);
		assertThat(cancel(customer, morning)).hasStatusOk();

		MvcTestResult day = api.get(business.owner(), "/api/businesses/{b}/appointments?date={d}", business.id(), DAY);
		// Cancelling 10:00 also created a hold for the waitlist. Nobody is waiting, so the hold is
		// either still HELD or already RELEASED, which the day view leaves out; it is skipped here.
		assertThat(day).hasStatusOk().bodyJson().extractingPath("$[?(@.status != 'HELD')].startAt").asArray()
				.containsExactly(at("09:00").toInstant().toString(), at("10:00").toInstant().toString(),
						at("12:00").toInstant().toString());
		assertThat(day).bodyJson().extractingPath("$[?(@.id == '" + morning + "')].status").asArray()
				.containsExactly("CANCELLED");
		assertThat(day).bodyJson().extractingPath("$[?(@.status == 'BOOKED')].customer.id").asArray()
				.containsOnly(customerId.toString());
		assertThat(day).bodyJson().extractingPath("$[?(@.status == 'BOOKED')].customer.fullName").asArray()
				.containsOnly("Test");
		assertThat(day).bodyJson().extractingPath("$[?(@.status == 'HELD')].customer").asArray()
				.allSatisfy(customer -> assertThat(customer).isNull());

		assertThat(api.get(business.owner(), "/api/businesses/{b}/appointments?date={d}&staffId={s}", business.id(),
				DAY, otherStaffId)).hasStatusOk()
				.bodyJson().extractingPath("$[*].startAt").asArray().containsExactly(at("09:00").toInstant().toString());
	}

	@Test
	void onlyTheOwnerSeesTheDay() {
		book(at("12:00"));
		String uri = "/api/businesses/{b}/appointments?date={d}";

		assertThat(api.get(customer, uri, business.id(), DAY)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(api.get(api.business("Europe/Istanbul").owner(), uri, business.id(), DAY))
				.as("the owner of another business").hasStatus(HttpStatus.FORBIDDEN);
		assertThat(api.get(null, uri, business.id(), DAY)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(api.get(business.owner(), "/api/businesses/{b}/appointments", business.id()))
				.as("no date").hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void doesNotExposeAppointmentsOfAnotherBusiness() {
		String appointmentId = TestApi.id(book(at("12:00")));
		Business other = api.business("Europe/Istanbul");

		for (String token : new String[] { customer, other.owner() }) {
			assertThat(api.get(token, "/api/businesses/{b}/appointments/{a}", other.id(), appointmentId))
					.hasStatus(HttpStatus.NOT_FOUND);
		}
	}

	private MvcTestResult book(OffsetDateTime startAt) {
		return bookAs(customer, startAt);
	}

	private MvcTestResult bookAs(String token, OffsetDateTime startAt) {
		return api.send(HttpMethod.POST, token, "/api/businesses/{b}/appointments", """
				{"staffId": "%s", "serviceId": "%s", "startAt": "%s"}
				""".formatted(staffId, serviceId, startAt), business.id());
	}

	private MvcTestResult get(String token, String appointmentId) {
		return api.get(token, "/api/businesses/{b}/appointments/{a}", business.id(), appointmentId);
	}

	private MvcTestResult cancel(String token, String appointmentId) {
		return api.send(HttpMethod.POST, token, "/api/businesses/{b}/appointments/{a}/cancel", null, business.id(),
				appointmentId);
	}

	private static OffsetDateTime at(String localTime) {
		return DAY.atTime(LocalTime.parse(localTime)).atZone(ISTANBUL).toOffsetDateTime();
	}

}
