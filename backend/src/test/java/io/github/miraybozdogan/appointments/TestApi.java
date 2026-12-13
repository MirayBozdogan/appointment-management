package io.github.miraybozdogan.appointments;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Sets up what a test needs around the endpoint it tests, through the API as clients do:
 * users with access tokens, and businesses with their services and staff.
 */
public final class TestApi {

	private final MockMvcTester mvc;

	private final TestUsers users;

	public TestApi(MockMvcTester mvc, JdbcClient jdbc, JwtEncoder jwtEncoder) {
		this.mvc = mvc;
		this.users = new TestUsers(jdbc, jwtEncoder);
	}

	public TestUsers users() {
		return users;
	}

	/**
	 * @param owner the {@code Authorization} header value of the business's owner
	 */
	public record Business(String id, String owner) {
	}

	/** A new business, owned by a new user. */
	public Business business(String timezone) {
		String owner = users.newUser();
		String slug = "test-" + UUID.randomUUID().toString().substring(0, 8);
		MvcTestResult result = send(HttpMethod.POST, owner, "/api/businesses", """
				{"name": "Test", "slug": "%s", "timezone": "%s"}
				""".formatted(slug, timezone));
		assertThat(result).hasStatus(HttpStatus.CREATED);
		return new Business(id(result), owner);
	}

	/** @return the id of a new service of the business */
	public String service(Business business, String name, int durationMinutes) {
		MvcTestResult result = send(HttpMethod.POST, business.owner(), "/api/businesses/{b}/services", """
				{"name": "%s", "durationMinutes": %d, "priceCents": 50000}
				""".formatted(name, durationMinutes), business.id());
		assertThat(result).hasStatus(HttpStatus.CREATED);
		return id(result);
	}

	/** @return the id of a new staff member who performs the services and has no working hours yet */
	public String staff(Business business, String name, String... serviceIds) {
		MvcTestResult result = send(HttpMethod.POST, business.owner(), "/api/businesses/{b}/staff", """
				{"displayName": "%s"}
				""".formatted(name), business.id());
		assertThat(result).hasStatus(HttpStatus.CREATED);
		String staffId = id(result);
		String ids = String.join("\", \"", serviceIds);
		assertThat(send(HttpMethod.PUT, business.owner(), "/api/businesses/{b}/staff/{s}/services",
				"{\"serviceIds\": [" + (ids.isEmpty() ? "" : "\"" + ids + "\"") + "]}", business.id(), staffId))
				.hasStatusOk();
		return staffId;
	}

	/** @param intervals the request body, for example from {@link #everyDay(String, String)} */
	public void workingHours(Business business, String staffId, String intervals) {
		assertThat(send(HttpMethod.PUT, business.owner(), "/api/businesses/{b}/staff/{s}/working-hours", intervals,
				business.id(), staffId)).hasStatusOk();
	}

	/**
	 * @param token the {@code Authorization} header value, or null to send none
	 * @param json  the request body, or null to send none
	 */
	public MvcTestResult send(HttpMethod method, String token, String uri, String json, Object... vars) {
		MockMvcTester.MockMvcRequestBuilder request = mvc.method(method).uri(uri, vars);
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, token);
		}
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return request.exchange();
	}

	/** @param token the {@code Authorization} header value, or null to send none */
	public MvcTestResult get(String token, String uri, Object... vars) {
		return send(HttpMethod.GET, token, uri, null, vars);
	}

	/** Working hours from {@code start} to {@code end} on every day of the week. */
	public static String everyDay(String start, String end) {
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

	/** @return the id at the end of the {@code Location} header of a 201 response */
	public static String id(MvcTestResult result) {
		String location = result.getResponse().getHeader("Location");
		return location.substring(location.lastIndexOf('/') + 1);
	}

}
