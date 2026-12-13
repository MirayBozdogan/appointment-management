package io.github.miraybozdogan.appointments.identity.internal;

/**
 * @param expiresIn seconds until the access token expires
 */
record TokenResponse(String accessToken, String tokenType, long expiresIn) {
}
