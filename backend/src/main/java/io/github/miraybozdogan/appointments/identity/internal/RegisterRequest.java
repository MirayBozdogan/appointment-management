package io.github.miraybozdogan.appointments.identity.internal;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param password at most 72 characters, because BCrypt only uses the first 72 bytes
 * @param phone    optional
 */
record RegisterRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Size(min = 8, max = 72) String password,
		@NotBlank @Size(max = 120) String fullName,
		@Size(max = 30) String phone) {
}
