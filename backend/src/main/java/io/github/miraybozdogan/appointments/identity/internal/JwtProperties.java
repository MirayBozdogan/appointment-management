package io.github.miraybozdogan.appointments.identity.internal;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param secret key for signing access tokens with HS256; at least 32 bytes (256 bits)
 * @param ttl    how long an access token is valid
 */
@Validated
@ConfigurationProperties("appointments.jwt")
record JwtProperties(@NotNull @Size(min = 32) String secret, @NotNull Duration ttl) {
}
