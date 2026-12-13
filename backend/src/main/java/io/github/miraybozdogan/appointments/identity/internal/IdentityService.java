package io.github.miraybozdogan.appointments.identity.internal;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.identity.IdentityApi;
import io.github.miraybozdogan.appointments.identity.UserSummary;

@Service
@Transactional(readOnly = true)
class IdentityService implements IdentityApi {

	private final UserRepository users;

	private final BusinessMembershipRepository memberships;

	IdentityService(UserRepository users, BusinessMembershipRepository memberships) {
		this.users = users;
		this.memberships = memberships;
	}

	@Override
	public UUID currentUserId() {
		// Spring Security has already checked the token's signature, expiry and issuer.
		if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token)) {
			throw new AuthenticationCredentialsNotFoundException("Sign in to do this");
		}
		UUID userId = UUID.fromString(token.getToken().getSubject());
		// A valid token can outlive its account, for example after a database reset.
		if (!users.existsById(userId)) {
			throw new AuthenticationCredentialsNotFoundException("The account of this token does not exist");
		}
		return userId;
	}

	@Override
	public boolean isOwner(UUID businessId) {
		return memberships.existsByIdAndRole(new MembershipId(currentUserId(), businessId), MembershipRole.OWNER);
	}

	@Override
	@Transactional
	public void addOwner(UUID businessId, UUID userId) {
		memberships.save(new BusinessMembership(userId, businessId, MembershipRole.OWNER));
	}

	@Override
	public void requireOwner(UUID businessId) {
		if (!isOwner(businessId)) {
			throw new AccessDeniedException("Only the owner of this business can do this");
		}
	}

	@Override
	public List<UUID> ownedBusinessIds() {
		return memberships.findBusinessIds(currentUserId(), MembershipRole.OWNER);
	}

	@Override
	public List<UserSummary> users(Collection<UUID> userIds) {
		return users.findAllById(userIds).stream().map(User::toSummary).toList();
	}

}
