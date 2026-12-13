package io.github.miraybozdogan.appointments.business.internal;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.business.BusinessApi;
import io.github.miraybozdogan.appointments.business.BusinessNotFoundException;
import io.github.miraybozdogan.appointments.business.BusinessView;
import io.github.miraybozdogan.appointments.identity.IdentityApi;

@Service
@Transactional(readOnly = true)
class BusinessService implements BusinessApi {

	private final BusinessRepository businesses;

	private final IdentityApi identity;

	BusinessService(BusinessRepository businesses, IdentityApi identity) {
		this.businesses = businesses;
		this.identity = identity;
	}

	@Override
	public BusinessView get(UUID id) {
		return businesses.findById(id)
				.map(Business::toView)
				.orElseThrow(() -> new BusinessNotFoundException(id));
	}

	BusinessView getBySlug(String slug) {
		return businesses.findBySlug(slug)
				.map(Business::toView)
				.orElseThrow(() -> new UnknownSlugException(slug));
	}

	List<BusinessView> listOwnedByCurrentUser() {
		List<UUID> ids = identity.ownedBusinessIds();
		return ids.isEmpty() ? List.of()
				: businesses.findByIdInOrderByName(ids).stream().map(Business::toView).toList();
	}

	@Transactional
	BusinessView create(CreateBusinessRequest request) {
		UUID ownerId = identity.currentUserId();
		ZoneId timezone = parseTimezone(request.timezone());
		if (businesses.existsBySlug(request.slug())) {
			throw new SlugAlreadyTakenException(request.slug());
		}
		int offerTtl = request.offerTtlMinutes() != null
				? request.offerTtlMinutes()
				: Business.DEFAULT_OFFER_TTL_MINUTES;

		BusinessView created = businesses.save(
				new Business(request.name().trim(), request.slug(), timezone, offerTtl)).toView();
		identity.addOwner(created.id(), ownerId);
		return created;
	}

	private static ZoneId parseTimezone(String value) {
		try {
			return ZoneId.of(value);
		}
		catch (DateTimeException e) {
			throw new InvalidTimezoneException(value);
		}
	}

}
