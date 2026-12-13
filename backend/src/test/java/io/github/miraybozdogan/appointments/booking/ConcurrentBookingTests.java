package io.github.miraybozdogan.appointments.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtEncoder;

import io.github.miraybozdogan.appointments.TestUsers;
import io.github.miraybozdogan.appointments.TestcontainersConfiguration;

/**
 * The central guarantee of the project: when many customers try to book the same slot at the
 * same moment, exactly one succeeds. Runs over real HTTP against a real PostgreSQL, so each
 * request has its own thread, transaction and database connection.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ConcurrentBookingTests {

	static final int CONCURRENT_REQUESTS = 20;

	@LocalServerPort
	int port;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	DataSource dataSource;

	@Autowired
	JwtEncoder jwtEncoder;

	/** Owns the businesses that the tests create. */
	String owner;

	final HttpClient http = HttpClient.newHttpClient();

	String businessId;

	String serviceId;

	String staffId;

	@BeforeEach
	void setUp() throws Exception {
		owner = new TestUsers(jdbc, jwtEncoder).newUser();
		businessId = createBusiness();
		serviceId = id(send("POST", "/api/businesses/" + businessId + "/services", """
				{"name": "Saç kesimi", "durationMinutes": 30, "priceCents": 50000}
				"""));
		staffId = id(send("POST", "/api/businesses/" + businessId + "/staff", """
				{"displayName": "Ayşe"}
				"""));
		send("PUT", "/api/businesses/" + businessId + "/staff/" + staffId + "/services", """
				{"serviceIds": ["%s"]}
				""".formatted(serviceId));
		send("PUT", "/api/businesses/" + businessId + "/staff/" + staffId + "/working-hours",
				BookingApiTests.everyDay("09:00", "18:00"));
	}

	@Test
	void onlyOneOfManyConcurrentBookingsForTheSameSlotSucceeds() throws Exception {
		// All threads wait at the gate and are released together to maximise contention.
		CountDownLatch gate = new CountDownLatch(1);
		List<Future<Integer>> statuses = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_REQUESTS)) {
			for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
				statuses.add(pool.submit(() -> {
					gate.await();
					return book("14:00");
				}));
			}
			gate.countDown();

			List<Integer> results = new ArrayList<>();
			for (Future<Integer> status : statuses) {
				results.add(status.get());
			}

			assertThat(results).filteredOn(s -> s == 201).hasSize(1);
			assertThat(results).filteredOn(s -> s == 409).hasSize(CONCURRENT_REQUESTS - 1);
		}

		Integer booked = jdbc.sql("SELECT count(*) FROM appointment WHERE staff_id = ?::uuid AND status = 'BOOKED'")
				.param(staffId)
				.query(Integer.class)
				.single();
		assertThat(booked).isEqualTo(1);
	}

	/**
	 * Builds the deadlock that concurrent bookings can run into, step by step: another
	 * transaction holds an uncommitted row that the booking has to wait for, and then itself
	 * waits for the booking's row. PostgreSQL aborts one of the two; the booking must then get
	 * 409 like any other lost race, not 500.
	 */
	@Test
	void bookingThatLosesADeadlockIsRejectedAsConflict() throws Exception {
		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (Statement statement = other.createStatement()) {
				// The deadlock is detected, and its victim chosen, by the transaction that has
				// waited for deadlock_timeout (1 s by default). A longer timeout here makes the
				// booking the victim.
				statement.execute("SET deadlock_timeout = '30s'");
			}
			insertBooked(other, "14:15", "14:30");

			// 14:00-14:30 overlaps the uncommitted row above, so the booking waits for it.
			CompletableFuture<Integer> booking = CompletableFuture.supplyAsync(() -> {
				try {
					return book("14:00");
				}
				catch (Exception e) {
					throw new IllegalStateException(e);
				}
			});
			await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql("""
					SELECT count(*) FROM pg_stat_activity
					WHERE datname = current_database() AND wait_event_type = 'Lock'""")
					.query(Integer.class).single() == 1);

			// Overlaps the booking's row: now each transaction waits for the other.
			insertBooked(other, "14:00", "14:15");

			assertThat(booking.get(10, TimeUnit.SECONDS)).isEqualTo(409);
			other.rollback();
		}
	}

	private int book(String localTime) throws Exception {
		return send("POST", "/api/businesses/" + businessId + "/appointments", """
				{"staffId": "%s", "serviceId": "%s", "customerId": "%s", "startAt": "%s"}
				""".formatted(staffId, serviceId, UUID.randomUUID(), at(localTime))).statusCode();
	}

	private void insertBooked(Connection connection, String start, String end) throws Exception {
		try (PreparedStatement insert = connection.prepareStatement("""
				INSERT INTO appointment (id, business_id, staff_id, service_id, customer_id, start_at, end_at, status)
				VALUES (?, ?::uuid, ?::uuid, ?::uuid, ?, ?, ?, 'BOOKED')""")) {
			insert.setObject(1, UUID.randomUUID());
			insert.setString(2, businessId);
			insert.setString(3, staffId);
			insert.setString(4, serviceId);
			insert.setObject(5, UUID.randomUUID());
			insert.setObject(6, at(start));
			insert.setObject(7, at(end));
			insert.executeUpdate();
		}
	}

	private static OffsetDateTime at(String localTime) {
		return BookingApiTests.DAY.atTime(LocalTime.parse(localTime)).atZone(BookingApiTests.ISTANBUL)
				.toOffsetDateTime();
	}

	private String createBusiness() throws Exception {
		String slug = "concurrency-" + UUID.randomUUID().toString().substring(0, 8);
		return id(send("POST", "/api/businesses", """
				{"name": "Test", "slug": "%s", "timezone": "Europe/Istanbul"}
				""".formatted(slug)));
	}

	private HttpResponse<String> send(String method, String path, String json) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.header("Content-Type", "application/json")
				.header("Authorization", owner)
				.method(method, HttpRequest.BodyPublishers.ofString(json))
				.build();
		return http.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private static String id(HttpResponse<String> response) {
		String location = response.headers().firstValue("Location").orElseThrow();
		return location.substring(location.lastIndexOf('/') + 1);
	}

}
