package io.github.miraybozdogan.appointments.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneOffsetTransition;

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
class AvailabilityApiTests {

	static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	/** A day one week ahead; working hours are set for every day, so the weekday does not matter. */
	static final LocalDate DAY = LocalDate.now(ISTANBUL).plusDays(7);

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JwtEncoder jwtEncoder;

	TestApi api;

	/** The {@code Authorization} header value of the customer who books. */
	String customer;

	@BeforeEach
	void signIn() {
		api = new TestApi(mvc, jdbc, jwtEncoder);
		customer = api.users().newUser();
	}

	@Test
	void listsStartTimesWhereTheWholeServiceFitsInWorkingHours() {
		Setup s = setUp("09:00", "10:00", 30);

		assertThat(availability(s, DAY)).hasStatusOk().bodyJson().extractingPath("$.slots")
				.asArray().containsExactly((Object[]) localTimes("09:00", "09:15", "09:30"));
	}

	@Test
	void excludesStartTimesThatOverlapAnAppointmentButKeepsBackToBack() {
		Setup s = setUp("09:00", "11:00", 30);
		book(s, at("09:30"));

		assertThat(availability(s, DAY)).hasStatusOk().bodyJson().extractingPath("$.slots")
				.asArray().containsExactly((Object[]) localTimes("09:00", "10:00", "10:15", "10:30"));
	}

	@Test
	void returnsTheBusinessTimezoneAndNoSlotsForAPastDay() {
		Setup s = setUp("09:00", "18:00", 30);

		MvcTestResult result = availability(s, LocalDate.now(ISTANBUL).minusDays(1));
		assertThat(result).hasStatusOk().bodyJson().extractingPath("$.timezone").isEqualTo("Europe/Istanbul");
		assertThat(result).bodyJson().extractingPath("$.slots").asArray().isEmpty();
	}

	@Test
	void rejectsServiceTheStaffMemberDoesNotPerform() {
		Setup s = setUp("09:00", "18:00", 30);
		String otherServiceId = api.service(s.business, "Boya", 60);

		assertThat(mvc.get().uri("/api/businesses/{b}/availability?staffId={s}&serviceId={v}&date={d}",
				s.business.id(), s.staffId, otherServiceId, DAY)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void rejectsMissingDate() {
		Setup s = setUp("09:00", "18:00", 30);

		assertThat(mvc.get().uri("/api/businesses/{b}/availability?staffId={s}&serviceId={v}",
				s.business.id(), s.staffId, s.serviceId)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	/**
	 * Berlin skips 02:00-03:00 local time on the last Sunday of March (ADR 0004). Slots before the
	 * change have offset +01:00, slots after it +02:00, the lost hour offers nothing, and booking
	 * accepts a slot listed after the change.
	 */
	@Test
	void skipsTheLocalHourLostToDaylightSavingTime() {
		LocalDate day = nextSpringForward(ZoneId.of("Europe/Berlin")).getDateTimeBefore().toLocalDate();
		Setup s = setUp("Europe/Berlin", "01:00", "04:00", 30);

		assertThat(availability(s, day)).hasStatusOk().bodyJson().extractingPath("$.slots").asArray()
				.containsExactly(day + "T01:00:00+01:00", day + "T01:15:00+01:00", day + "T01:30:00+01:00",
						day + "T01:45:00+01:00", day + "T03:00:00+02:00", day + "T03:15:00+02:00",
						day + "T03:30:00+02:00");
		book(s, OffsetDateTime.parse(day + "T03:00:00+02:00"));
	}

	record Setup(Business business, String serviceId, String staffId) {
	}

	private Setup setUp(String start, String end, int durationMinutes) {
		return setUp("Europe/Istanbul", start, end, durationMinutes);
	}

	private Setup setUp(String timezone, String start, String end, int durationMinutes) {
		Business business = api.business(timezone);
		String serviceId = api.service(business, "Saç kesimi", durationMinutes);
		String staffId = api.staff(business, "Ayşe", serviceId);
		api.workingHours(business, staffId, TestApi.everyDay(start, end));
		return new Setup(business, serviceId, staffId);
	}

	private MvcTestResult availability(Setup s, LocalDate date) {
		return mvc.get().uri("/api/businesses/{b}/availability?staffId={s}&serviceId={v}&date={d}",
				s.business.id(), s.staffId, s.serviceId, date).exchange();
	}

	private void book(Setup s, OffsetDateTime startAt) {
		assertThat(api.send(HttpMethod.POST, customer, "/api/businesses/{b}/appointments", """
				{"staffId": "%s", "serviceId": "%s", "startAt": "%s"}
				""".formatted(s.staffId, s.serviceId, startAt), s.business.id())).hasStatus(HttpStatus.CREATED);
	}

	/** The next change where clocks jump forward, at least a day away so its slots are in the future. */
	private static ZoneOffsetTransition nextSpringForward(ZoneId zone) {
		ZoneOffsetTransition transition = zone.getRules().nextTransition(Instant.now().plus(Duration.ofDays(1)));
		while (!transition.isGap()) {
			transition = zone.getRules().nextTransition(transition.getInstant());
		}
		return transition;
	}

	private static OffsetDateTime at(String localTime) {
		return DAY.atTime(LocalTime.parse(localTime)).atZone(ISTANBUL).toOffsetDateTime();
	}

	/** The JSON strings the API returns for these local times on {@link #DAY}. */
	private static String[] localTimes(String... localTimes) {
		String[] expected = new String[localTimes.length];
		for (int i = 0; i < localTimes.length; i++) {
			expected[i] = at(localTimes[i]).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
		}
		return expected;
	}

}
