package io.github.miraybozdogan.appointments.identity.internal;

import java.util.UUID;

/** A user as the API shows it: never with the password hash. */
record UserView(UUID id, String email, String fullName, String phone) {
}
