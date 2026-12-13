package io.github.miraybozdogan.appointments.identity.internal;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import io.github.miraybozdogan.appointments.identity.UserSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
class User {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	private String email;

	@Column(name = "password_hash")
	private String passwordHash;

	@Column(name = "full_name")
	private String fullName;

	private String phone;

	@CreationTimestamp
	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	protected User() {
		// for JPA
	}

	User(String email, String passwordHash, String fullName, String phone) {
		this.email = email;
		this.passwordHash = passwordHash;
		this.fullName = fullName;
		this.phone = phone;
	}

	UUID id() {
		return id;
	}

	String passwordHash() {
		return passwordHash;
	}

	UserSummary toSummary() {
		return new UserSummary(id, fullName, email, phone);
	}

	UserView toView() {
		return new UserView(id, email, fullName, phone);
	}

}
