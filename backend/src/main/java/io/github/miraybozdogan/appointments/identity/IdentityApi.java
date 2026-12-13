package io.github.miraybozdogan.appointments.identity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Who is calling and what they may do. Services call it before they change anything, so that
 * every rule is visible in the code that it protects.
 * <p>
 * The exceptions are Spring Security's own: it answers 401 when nobody is signed in and 403
 * when the signed-in user may not do something.
 */
public interface IdentityApi {

	/**
	 * @return the id of the signed-in user
	 * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
	 *         if the request has no valid access token, or its account does not exist (any more)
	 */
	UUID currentUserId();

	/**
	 * @return whether the signed-in user owns the business
	 * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
	 *         if nobody is signed in
	 */
	boolean isOwner(UUID businessId);

	/**
	 * Makes a user the owner of a business that was just created, in the caller's transaction.
	 */
	void addOwner(UUID businessId, UUID userId);

	/**
	 * @throws org.springframework.security.access.AccessDeniedException if the signed-in user
	 *         does not own the business (or the business does not exist)
	 * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
	 *         if nobody is signed in
	 */
	void requireOwner(UUID businessId);

	/**
	 * @return the ids of the businesses the signed-in user owns, in no particular order
	 * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
	 *         if nobody is signed in
	 */
	List<UUID> ownedBusinessIds();

	/**
	 * Names and contact details, for a business's owner who sees who booked. Ids that do not
	 * exist are left out. Callers check that the signed-in user may see them.
	 */
	List<UserSummary> users(Collection<UUID> userIds);

}
