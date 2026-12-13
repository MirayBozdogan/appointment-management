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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import io.github.miraybozdogan.appointments.TestApi;
import io.github.miraybozdogan.appointments.TestApi.Business;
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

	TestApi api;

	Business business;

	String businessId;

	String serviceId;

	String staffId;

	/** The customer whose appointments the tests book and cancel. */
	UUID bookerId;

	String booker;

	/** The {@code Authorization} header value of each waitlist entry's customer, by entry id. */
	final Map<String, String> customers = new HashMap<>();

	@BeforeEach
	void setUp() {
		api = new TestApi(mvc, jdbc, jwtEncoder);
		business = api.business("Europe/Istanbul");
		businessId = business.id();
		serviceId = api.service(business, "Saç kesimi", 30);
		staffId = createStaff("Ayşe");
		bookerId = api.users().create();
		booker = api.users().bearer(bookerId);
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
		assertThat(bookAt(at("11:00"))).hasStatus(HttpStatus.CONFLICT);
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
		assertThat(bookAt(at("11:00"))).hasStatus(HttpStatus.CREATED);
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
				.params(appointmentId, businessId, staffId, serviceId, bookerId, start.atOffset(ZoneOffset.UTC),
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

		assertThat(answer(offer, "accept")).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("ACCEPTED");

		assertThat(status(offer.holdAppointmentId())).isEqualTo("BOOKED");
		assertThat(jdbc.sql("SELECT customer_id FROM appointment WHERE id = ?").param(offer.holdAppointmentId())
				.query(UUID.class).single())
				.isEqualTo(jdbc.sql("SELECT customer_id FROM waitlist_entry WHERE id = ?::uuid").param(entryId)
						.query(UUID.class).single());
		assertThat(entry(entryId)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("FULFILLED");
		// The appointment is now the customer's own, so they can see it.
		assertThat(api.get(customers.get(entryId), "/api/businesses/{b}/appointments/{a}", businessId,
				offer.holdAppointmentId())).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("BOOKED");

		// An offer is answered only once.
		assertThat(answer(offer, "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(answer(offer, "decline")).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void decliningOffersTheSlotToTheNextEntryAndReleasesItWhenNobodyIsLeft() {
		String appointmentId = book(at("11:00"));
		String first = join(null, at("10:00"), at("12:00"));
		String second = join(staffId, at("09:00"), at("18:00"));
		cancel(appointmentId);
		OfferRow firstOffer = awaitOffers(1).getFirst();
		assertThat(firstOffer.waitlistEntryId()).hasToString(first);

		assertThat(answer(firstOffer, "decline")).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("DECLINED");

		// The next offer is made in the same request, not by the listener.
		OfferRow secondOffer = pendingOffer();
		assertThat(secondOffer.waitlistEntryId()).hasToString(second);
		assertThat(secondOffer.holdAppointmentId()).isEqualTo(firstOffer.holdAppointmentId());
		assertThat(status(firstOffer.holdAppointmentId())).isEqualTo("HELD");

		assertThat(answer(secondOffer, "decline")).hasStatusOk();

		assertThat(status(firstOffer.holdAppointmentId())).isEqualTo("RELEASED");
		// Declining keeps the customer on the waitlist for other slots.
		assertThat(entry(first)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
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

		assertThat(answer(offer, "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(pendingOffer().id()).isEqualTo(offer.id());
		assertThat(status(offer.holdAppointmentId())).isEqualTo("HELD");
	}

	@Test
	void acceptingFailsAndChangesNothingWhenTheEntryWasCancelled() {
		String appointmentId = book(at("11:00"));
		String entryId = join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		assertThat(api.send(HttpMethod.POST, customers.get(entryId), "/api/businesses/{b}/waitlist/{e}/cancel", null,
				businessId, entryId)).hasStatusOk();

		assertThat(answer(offer, "accept")).hasStatus(HttpStatus.CONFLICT);
		assertThat(pendingOffer().id()).isEqualTo(offer.id());
		assertThat(status(offer.holdAppointmentId())).isEqualTo("HELD");
	}

	@Test
	void theCustomerSeesTheirOffersWithTheSlotTheyOffer() {
		String appointmentId = book(at("11:00"));
		join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();

		// The customer cannot read the held appointment itself, so the offer carries the slot.
		MvcTestResult mine = api.get(customerOf(offer), "/api/me/offers");
		assertThat(mine).hasStatusOk().bodyJson().extractingPath("$[*].id").asArray()
				.containsExactly(offer.id().toString());
		assertThat(mine).bodyJson().extractingPath("$[0].businessId").isEqualTo(businessId);
		assertThat(mine).bodyJson().extractingPath("$[0].staffId").isEqualTo(staffId);
		assertThat(mine).bodyJson().extractingPath("$[0].startAt").isEqualTo(at("11:00").toInstant().toString());
		assertThat(mine).bodyJson().extractingPath("$[0].status").isEqualTo("PENDING");

		assertThat(answer(offer, "decline")).hasStatusOk()
				.bodyJson().extractingPath("$.startAt").isEqualTo(at("11:00").toInstant().toString());
		assertThat(api.get(customerOf(offer), "/api/me/offers")).hasStatusOk()
				.bodyJson().extractingPath("$[*].status").asArray().containsExactly("DECLINED");

		assertThat(api.get(booker, "/api/me/offers")).hasStatusOk()
				.bodyJson().extractingPath("$").asArray().isEmpty();
		assertThat(api.get(null, "/api/me/offers")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void onlyTheCustomerSeesAndAnswersTheirOffer() {
		String appointmentId = book(at("11:00"));
		join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		String uri = "/api/businesses/{b}/offers/{o}";

		// For another customer, and for the business's owner too, the offer does not exist.
		for (String other : new String[] { api.users().newUser(), business.owner() }) {
			assertThat(api.get(other, uri, businessId, offer.id())).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(api.send(HttpMethod.POST, other, uri + "/accept", null, businessId, offer.id()))
					.hasStatus(HttpStatus.NOT_FOUND);
			assertThat(api.send(HttpMethod.POST, other, uri + "/decline", null, businessId, offer.id()))
					.hasStatus(HttpStatus.NOT_FOUND);
		}
		assertThat(api.get(null, uri, businessId, offer.id())).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(api.send(HttpMethod.POST, null, uri + "/accept", null, businessId, offer.id()))
				.hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(api.get(customerOf(offer), uri, businessId, offer.id())).hasStatusOk()
				.bodyJson().extractingPath("$.status").isEqualTo("PENDING");
	}

	@Test
	void doesNotExposeOffersOfAnotherBusiness() {
		String appointmentId = book(at("11:00"));
		join(null, at("10:00"), at("12:00"));
		cancel(appointmentId);
		OfferRow offer = awaitOffers(1).getFirst();
		String otherBusinessId = api.business("Europe/Istanbul").id();

		assertThat(api.get(customerOf(offer), "/api/businesses/{b}/offers/{o}", otherBusinessId, offer.id()))
				.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(api.send(HttpMethod.POST, customerOf(offer), "/api/businesses/{b}/offers/{o}/accept", null,
				otherBusinessId, offer.id())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(api.get(customerOf(offer), "/api/businesses/{b}/offers/{o}", businessId, offer.id()))
				.hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("PENDING");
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
			assertThat(entry(entryId)).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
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

	private MvcTestResult answer(OfferRow offer, String action) {
		return api.send(HttpMethod.POST, customerOf(offer), "/api/businesses/{b}/offers/{o}/" + action, null,
				businessId, offer.id());
	}

	private String customerOf(OfferRow offer) {
		return customers.get(offer.waitlistEntryId().toString());
	}

	/** The waitlist entry, as its customer sees it. */
	private MvcTestResult entry(String entryId) {
		return api.get(customers.get(entryId), "/api/businesses/{b}/waitlist/{e}", businessId, entryId);
	}

	private String status(UUID appointmentId) {
		return jdbc.sql("SELECT status FROM appointment WHERE id = ?").param(appointmentId).query(String.class)
				.single();
	}

	private String createStaff(String name) {
		String id = api.staff(business, name, serviceId);
		api.workingHours(business, id, TestApi.everyDay("09:00", "18:00"));
		return id;
	}

	private String book(OffsetDateTime startAt) {
		MvcTestResult result = bookAt(startAt);
		assertThat(result).hasStatus(HttpStatus.CREATED);
		return TestApi.id(result);
	}

	private MvcTestResult bookAt(OffsetDateTime startAt) {
		return api.send(HttpMethod.POST, booker, "/api/businesses/{b}/appointments", """
				{"staffId": "%s", "serviceId": "%s", "startAt": "%s"}
				""".formatted(staffId, serviceId, startAt), businessId);
	}

	private void cancel(String appointmentId) {
		assertThat(api.send(HttpMethod.POST, booker, "/api/businesses/{b}/appointments/{a}/cancel", null, businessId,
				appointmentId)).hasStatusOk();
	}

	/** Puts a new customer on the waitlist. */
	private String join(String preferredStaffId, OffsetDateTime from, OffsetDateTime to) {
		String customer = api.users().newUser();
		String preferred = preferredStaffId == null ? "null" : "\"" + preferredStaffId + "\"";
		MvcTestResult result = api.send(HttpMethod.POST, customer, "/api/businesses/{b}/waitlist", """
				{"serviceId": "%s", "preferredStaffId": %s, "desiredFrom": "%s", "desiredTo": "%s"}
				""".formatted(serviceId, preferred, from, to), businessId);
		assertThat(result).hasStatus(HttpStatus.CREATED);
		String entryId = TestApi.id(result);
		customers.put(entryId, customer);
		return entryId;
	}

	private static OffsetDateTime at(String localTime) {
		return DAY.atTime(LocalTime.parse(localTime)).atZone(ISTANBUL).toOffsetDateTime();
	}

}
