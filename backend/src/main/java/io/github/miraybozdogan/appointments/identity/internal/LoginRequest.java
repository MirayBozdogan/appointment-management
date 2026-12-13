package io.github.miraybozdogan.appointments.identity.internal;

import jakarta.validation.constraints.NotBlank;

record LoginRequest(@NotBlank String email, @NotBlank String password) {
}
