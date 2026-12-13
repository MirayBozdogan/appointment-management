package io.github.miraybozdogan.appointments.identity;

import java.util.UUID;

/**
 * A user's name and contact details, as a business's owner sees the customers who booked there.
 *
 * @param phone optional
 */
public record UserSummary(UUID id, String fullName, String email, String phone) {
}
