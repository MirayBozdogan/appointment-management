package io.github.miraybozdogan.appointments.waitlist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import io.github.miraybozdogan.appointments.TestUsers;
import io.github.miraybozdogan.appointments.TestcontainersConfiguration;

/**
 * What happens to a cancelled slot: the waitlist listener offers it to the oldest matching
 * entry, or releases it, and the customer accepts or declines the offer. The listener runs
 * asynchronously after the cancellation commits, so the tests wait for the first offer.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WaitlistOfferTests {

	static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	/** A day one week ahead; staff work 09:00-18:00 every day. */
	static final LocalDate DAY = LocalDate.now(ISTANBUL).plusDays(7);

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

	@BeforeEach
	void setUp() {
		owner = new TestUsers(jdbc, jwtEncoder).newUser();
		String slug = "offer-" + UUID.randomUUID().toString().substring(0, 8);
		businessId = id(post("/api/businesses", """
				{"name": "Test", "slug": "%s", "timezone": "Europe/Istanbul"}
				""".formatted(slug)));
		serviceId = id(post("/api/businesses/" + businessId + "/services", """
				{"name": "Saç kesimi", "durationMinutes": 30, "priceCents": 50000}
				"""));
		staffId = createStaff("Ayşe");
	}

	@Test
	void offersTheFreedSlotToTheOldestMatchingEntry() {
		String otherStaffId = createStaff("Mehmet");
		String appointmentId = book(at("11:00"));

		join(null, at("11:15"), at("13:00")); // window does not contain 11:00
		join(otherStaffId, at("09:00"), at("18:00")); // wants another staff member
		String oldest = join(null, at("10:00"), at("12:00"));
		join(staffId, at("09:00"), at("18:00")); // matches, but joined later

		cancel(appointmentId);

		List<OfferRow> offers = awaitOffers(1);
		OfferRow offer = offers.getFirst();
		assertThat(offer.waitlistEntryId()).hasToString(oldest);
		assertThat(offer.status()).isEqualTo("PENDING");
		assertThat(Duration.between(offer.offeredAt(), offer.expiresAt())).isEqualTo(Duration.ofMinutes(15));

		// The slot stays held while it is offered.
		assertThat(status(offer.holdAppointmentId())).isEqualTo("HELD");
		assertThat(post("/api/businesses/" + businessId + "/appointments", bookingJson(at("11:00"))))
				.hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void releasesTheHoldWhenNoEntryMatches() {
		String appointmentId = book(at("11:00"));
		join(null, at("14:00"), at("16:00"));

		cancel(appointmentId);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.sql("""
				SELECT count(*) FROM appointment WHERE business_id = ?::uuid AND status = 'RELEASED'""")
				.param(businessId).query(Integer.class).single()).isOne());
		assertThat(offers()).isEmpty();
		assertThat(post("/api/businesses/" + businessId + "/appointments", bookingJson(at("11:00"))))
				.hasStatus(HttpStatus.CREATED);
	}

	@Test
	void offerExpiresWhenTheSlotStartsIfThatIsSooner() {
		// Starts in 10 minutes, before the default 15-minute offer would end. The API only
		// books on the 15-minute grid, so the row is inserted directly.
		Instant start = Instant.now().plus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
		UUID appointmentId = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO appointment (id, business_id, staff_id, service_id, customer_id, start_at, end_at, status)
				VALUES (?, ?::uuid, ?::uuid, ?::uuid, ?, ?, ?, 'BOOKED')""")
				.params(appointmentId, businessId, staffId, serviceId, UUID.randomUUID(), start.atOffset(ZoneOffset.UTC),
						start.plus(30, ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC))
				.update();
		join(null, OffsetDateTime.now(ISTANBUL), OffsetDateTime.now(ISTANBUL).plusHours(2));

		cancel(appointmentId.toString());

		assertThat(awaitOffers(1).getFirst().expiresAt()).isEqualTo(start);
	}

	@Test
	void acceptingBooksTheSlotForTheCustomer() {
		String appointmentId = book(at("11:00"));
		String entryId = join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();

		assertThat(answer(offer.id(), "accept")).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");

		assertThat(status(offer.holdAppointmentId())).isEqualTo("BOOKED");
		assertThat(jdbc.sql("SELECT customer_id FROM appointment WHERE id = ?").param(offer.holdAppointmentId())
				.query(UUID.class).single())
				.isEqualTo(jdbc.sql("SELECT customer_id FROM waitlist_entry WHERE id = ?::uuid").param(entryId)
						.query(UUID.class).single());
		assertThat(mvc.get().uri("/api/businesses/{b}/waitlist/{e}", businessId, entryId)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("FULFILLED");

		// An offer is answered only once.
		assertThat(answer(offer.id(), "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(answer(offer.id(), "decline")).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void decliningOffersTheSlotToTheNextEntryAndReleasesItWhenNobodyIsLeft() {
		String appointmentId = book(at("11:00"));
		String first = join(null, at("10:00"), at("12:00"));
		String second = join(staffId, at("09:00"), at("18:00"));
		cancel(appointmentId);
		OfferRow firstOffer = awaitOffers(1).getFirst();
		assertThat(firstOffer.waitlistEntryId()).hasToString(first);

		assertThat(answer(firstOffer.id(), "decline")).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("DECLINED");

		// The next offer is made in the same request, not by the listener.
		OfferRow secondOffer = pendingOffer();
		assertThat(secondOffer.waitlistEntryId()).hasToString(second);
		assertThat(secondOffer.holdAppointmentId()).isEqualTo(firstOffer.holdAppointmentId());
		assertThat(status(firstOffer.holdAppointmentId())).isEqualTo("HELD");

		assertThat(answer(secondOffer.id(), "decline")).hasStatusOk();

		assertThat(status(firstOffer.holdAppointmentId())).isEqualTo("RELEASED");
		// Declining keeps the customer on the waitlist for other slots.
		assertThat(mvc.get().uri("/api/businesses/{b}/waitlist/{e}", businessId, first)).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
	}

	@Test
	void expiredOfferCannotBeAccepted() {
		String appointmentId = book(at("11:00"));
		join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		// The expiry job is off here, so the offer is still PENDING after its deadline: the case
		// the conditional update has to handle before the job gets to it.
		moveDeadlineIntoThePast(offer.id());

		assertThat(answer(offer.id(), "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(pendingOffer().id()).isEqualTo(offer.id());
		assertThat(status(offer.holdAppointmentId())).isEqualTo("HELD");
	}

	@Test
	void acceptingFailsAndChangesNothingWhenTheEntryWasCancelled() {
		String appointmentId = book(at("11:00"));
		String entryId = join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		assertThat(mvc.post().uri("/api/businesses/{b}/waitlist/{e}/cancel", businessId, entryId)).hasStatusOk();

		assertThat(answer(offer.id(), "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(pendingOffer().id()).isEqualTo(offer.id());
		assertThat(status(offer.holdAppointmentId())).isEqualTo("HELD");
	}

	@Test
	void doesNotExposeOffersOfAnotherBusiness() {
		String appointmentId = book(at("11:00"));
		join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		String otherBusinessId = id(post("/api/businesses", """
				{"name": "Other", "slug": "other-%s", "timezone": "Europe/Istanbul"}
				""".formatted(UUID.randomUUID().toString().substring(0, 8))));

		assertThat(mvc.get().uri("/api/businesses/{b}/offers/{o}", otherBusinessId, offer.id()))
				.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(mvc.post().uri("/api/businesses/{b}/offers/{o}/accept", otherBusinessId, offer.id()))
				.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(mvc.get().uri("/api/businesses/{b}/offers/{o}", businessId, offer.id())).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("PENDING");
	}

	/**
	 * With the expiry job running, every 200 ms instead of every 5 s. The other tests turn it
	 * off (src/test/resources/application.properties).
	 */
	@Nested
	@TestPropertySource(properties = { "appointments.offer-expiry.enabled=true",
			"appointments.offer-expiry.interval=200ms" })
	class WithExpiryJob {

		@Test
		void expiredOfferIsOfferedToTheNextEntry() {
			String appointmentId = book(at("11:00"));
			String first = join(null, at("10:00"), at("12:00"));
			String second = join(null, at("09:00"), at("18:00"));
			cancel(appointmentId);
			OfferRow firstOffer = awaitOffers(1).getFirst();
			assertThat(firstOffer.waitlistEntryId()).hasToString(first);

			moveDeadlineIntoThePast(firstOffer.id());

			List<OfferRow> offers = awaitOffers(2);
			assertThat(offers).filteredOn(offer -> offer.id().equals(firstOffer.id()))
					.singleElement().extracting(OfferRow::status).isEqualTo("EXPIRED");
			assertThat(pendingOffer().waitlistEntryId()).hasToString(second);
			assertThat(status(firstOffer.holdAppointmentId())).isEqualTo("HELD");
		}

		@Test
		void lastExpiredOfferReleasesTheHoldAndKeepsTheEntryWaiting() {
			String appointmentId = book(at("11:00"));
			String entryId = join(null, at("10:00"), at("12:00"));
			cancel(appointmentId);
			OfferRow offer = awaitOffers(1).getFirst();

			moveDeadlineIntoThePast(offer.id());

			await().atMost(Duration.ofSeconds(10))
					.untilAsserted(() -> assertThat(status(offer.holdAppointmentId())).isEqualTo("RELEASED"));
			assertThat(offers()).singleElement().extracting(OfferRow::status).isEqualTo("EXPIRED");
			// Only an accepted offer fulfills the entry; the customer keeps waiting for other slots.
			assertThat(mvc.get().uri("/api/businesses/{b}/waitlist/{e}", businessId, entryId)).hasStatusOk()
					.bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
		}

	}

	record OfferRow(UUID id, UUID waitlistEntryId, UUID holdAppointmentId, String status, Instant offeredAt,
			Instant expiresAt) {
	}

	private List<OfferRow> awaitOffers(int count) {
		await().atMost(Duration.ofSeconds(10)).until(() -> offers().size() == count);
		return offers();
	}

	private List<OfferRow> offers() {
		return jdbc.sql("""
				SELECT o.id, o.waitlist_entry_id, o.hold_appointment_id, o.status, o.offered_at, o.expires_at
				FROM offer o JOIN appointment a ON a.id = o.hold_appointment_id
				WHERE a.business_id = ?::uuid""")
				.param(businessId)
				.query(OfferRow.class)
				.list();
	}

	private void moveDeadlineIntoThePast(UUID offerId) {
		jdbc.sql("""
				UPDATE offer SET offered_at = now() - interval '20 minutes', expires_at = now() - interval '5 minutes'
				WHERE id = ?""").param(offerId).update();
	}

	private OfferRow pendingOffer() {
		return offers().stream().filter(offer -> offer.status().equals("PENDING")).findFirst().orElseThrow();
	}

	private MvcTestResult answer(UUID offerId, String action) {
		return mvc.post().uri("/api/businesses/{b}/offers/{o}/" + action, businessId, offerId).exchange();
	}

	private String status(UUID appointmentId) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = ?").param(appointmentId).query(String.class)
				.single();
	}

	private String createStaff(String name) {
		String id = id(post("/api/businesses/" + businessId + "/staff", """
				{"displayName": "%s"}
				""".formatted(name)));
		put("/api/businesses/" + businessId + "/staff/" + id + "/services", """
				{"serviceIds": ["%s"]}
				""".formatted(serviceId));
		put("/api/businesses/" + businessId + "/staff/" + id + "/working-hours", everyDay("09:00", "18:00"));
		return id;
	}

	private String book(OffsetDateTime startAt) {
		MvcTestResult result = post("/api/businesses/" + businessId + "/appointments", bookingJson(startAt));
		assertThat(result).hasStatus(HttpStatus.CREATED);
		return id(result);
	}

	private String bookingJson(OffsetDateTime startAt) {
		return """
				{"staffId": "%s", "serviceId": "%s", "customerId": "%s", "startAt": "%s"}
				""".formatted(staffId, serviceId, UUID.randomUUID(), startAt);
	}

	private void cancel(String appointmentId) {
		assertThat(mvc.post().uri("/api/businesses/{b}/appointments/{a}/cancel", businessId, appointmentId))
				.hasStatusOk();
	}

	private String join(String preferredStaffId, OffsetDateTime from, OffsetDateTime to) {
		String preferred = preferredStaffId == null ? "null" : "\"" + preferredStaffId + "\"";
		MvcTestResult result = post("/api/businesses/" + businessId + "/waitlist", """
				{"customerId": "%s", "serviceId": "%s", "preferredStaffId": %s, "desiredFrom": "%s", "desiredTo": "%s"}
				""".formatted(UUID.randomUUID(), serviceId, preferred, from, to));
		assertThat(result).hasStatus(HttpStatus.CREATED);
		return id(result);
	}

	private static OffsetDateTime at(String localTime) {
		return DAY.atTime(LocalTime.parse(localTime)).atZone(ISTANBUL).toOffsetDateTime();
	}

	private static String everyDay(String start, String end) {
		StringBuilder intervals = new StringBuilder();
		for (String day : new String[] { "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY",
				"SUNDAY" }) {
			if (!intervals.isEmpty()) {
				intervals.append(',');
			}
			intervals.append("""
					{"dayOfWeek": "%s", "start": "%s", "end": "%s"}""".formatted(day, start, end));
		}
		return "{\"intervals\": [" + intervals + "]}";
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).header(HttpHeaders.AUTHORIZATION, owner)
				.contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

	private void put(String uri, String json) {
		assertThat(mvc.put().uri(uri).header(HttpHeaders.AUTHORIZATION, owner)
				.contentType(MediaType.APPLICATION_JSON).content(json)).hasStatusOk();
	}

	private static String id(MvcTestResult result) {
		String location = result.getResponse().getHeader("Location");
		return location.substring(location.lastIndexOf('/') + 1);
	}

}
