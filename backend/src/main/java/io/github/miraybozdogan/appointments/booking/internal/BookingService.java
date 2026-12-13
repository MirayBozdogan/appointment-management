package io.github.miraybozdogan.appointments.booking.internal;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.miraybozdogan.appointments.booking.AppointmentCancelled;
import io.github.miraybozdogan.appointments.booking.AppointmentNotFoundException;
import io.github.miraybozdogan.appointments.booking.AppointmentStatus;
import io.github.miraybozdogan.appointments.booking.AppointmentView;
import io.github.miraybozdogan.appointments.booking.BookingApi;
import io.github.miraybozdogan.appointments.business.BusinessApi;
import io.github.miraybozdogan.appointments.business.BusinessView;
import io.github.miraybozdogan.appointments.catalog.CatalogApi;
import io.github.miraybozdogan.appointments.catalog.ServiceView;
import io.github.miraybozdogan.appointments.identity.IdentityApi;
import io.github.miraybozdogan.appointments.identity.UserSummary;
import io.github.miraybozdogan.appointments.staff.StaffApi;
import io.github.miraybozdogan.appointments.staff.StaffView;
import io.github.miraybozdogan.appointments.staff.WorkingInterval;

@Service
@Transactional(readOnly = true)
class BookingService implements BookingApi {

	/** Statuses that occupy a slot; must match the WHERE clause of appointment_no_overlap. */
	private static final Set<AppointmentStatus> ACTIVE_STATUSES =
			EnumSet.of(AppointmentStatus.BOOKED, AppointmentStatus.HELD);

	/**
	 * What the owner's day view shows. RELEASED is left out: it is a hold that nobody took,
	 * and its slot is free again.
	 */
	private static final Set<AppointmentStatus> DAY_VIEW_STATUSES =
			EnumSet.of(AppointmentStatus.BOOKED, AppointmentStatus.HELD, AppointmentStatus.CANCELLED);

	private static final String NO_OVERLAP_CONSTRAINT = "appointment_no_overlap";

	private static final String DEADLOCK_SQL_STATE = "40P01";

	private final AppointmentRepository appointments;

	private final BusinessApi businesses;

	private final CatalogApi catalog;

	private final StaffApi staff;

	private final IdentityApi identity;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	BookingService(AppointmentRepository appointments, BusinessApi businesses, CatalogApi catalog, StaffApi staff,
			IdentityApi identity, ApplicationEventPublisher events, Clock clock) {
		this.appointments = appointments;
		this.businesses = businesses;
		this.catalog = catalog;
		this.staff = staff;
		this.identity = identity;
		this.events = events;
		this.clock = clock;
	}

	@Override
	public AppointmentView get(UUID businessId, UUID appointmentId) {
		return find(businessId, appointmentId).toView();
	}

	@Override
	public List<AppointmentView> getAll(Collection<UUID> appointmentIds) {
		return appointments.findAllById(appointmentIds).stream().map(Appointment::toView).toList();
	}

	AppointmentView getForCurrentUser(UUID businessId, UUID appointmentId) {
		return findForCurrentUser(businessId, appointmentId).toView();
	}

	/** For the business's owner only. */
	List<BusinessAppointmentView> day(UUID businessId, LocalDate date, UUID staffId) {
		ZoneId zone = businesses.get(businessId).timezone();
		identity.requireOwner(businessId);
		// Days are not always 24 hours long (ADR 0004), so both ends come from the zone's rules.
		Instant from = date.atStartOfDay(zone).toInstant();
		Instant to = date.plusDays(1).atStartOfDay(zone).toInstant();
		List<Appointment> found = appointments.findForBusiness(businessId, DAY_VIEW_STATUSES, from, to).stream()
				.filter(appointment -> staffId == null || staffId.equals(appointment.toView().staffId()))
				.toList();

		Map<UUID, UserSummary> customers = identity.users(found.stream()
				.map(Appointment::customerId)
				.filter(Objects::nonNull)
				.distinct()
				.toList())
				.stream()
				.collect(Collectors.toMap(UserSummary::id, Function.identity()));
		return found.stream().map(appointment -> {
			AppointmentView view = appointment.toView();
			UserSummary customer = view.customerId() == null ? null : customers.get(view.customerId());
			return new BusinessAppointmentView(view.id(), view.staffId(), view.serviceId(), view.startAt(),
					view.endAt(), view.status(), customer);
		}).toList();
	}

	List<AppointmentView> listForCurrentUser() {
		return appointments.findByCustomerIdOrderByStartAtDesc(identity.currentUserId()).stream()
				.map(Appointment::toView)
				.toList();
	}

	/** Books for the signed-in user. */
	@Transactional
	AppointmentView book(UUID businessId, BookAppointmentRequest request) {
		UUID customerId = identity.currentUserId();
		BusinessView business = businesses.get(businessId);
		ServiceView service = catalog.get(businessId, request.serviceId());
		StaffView member = staff.get(businessId, request.staffId());

		if (!service.active()) {
			throw new BookingRejectedException("Service is not active");
		}
		if (!member.active()) {
			throw new BookingRejectedException("Staff member is not active");
		}
		if (!member.serviceIds().contains(service.id())) {
			throw new BookingRejectedException("Staff member does not perform this service");
		}

		Instant start = request.startAt().toInstant();
		Instant end = start.plus(Duration.ofMinutes(service.durationMinutes()));
		if (!start.isAfter(clock.instant())) {
			throw new BookingRejectedException("Appointments must start in the future");
		}
		checkGridAndWorkingHours(business.timezone(), start, end,
				staff.workingHours(businessId, member.id()));

		Appointment appointment = Appointment.book(businessId, member.id(), service.id(), customerId, start, end);
		try {
			// Flush now so a constraint violation surfaces here, inside this method.
			return appointments.saveAndFlush(appointment).toView();
		}
		catch (DataIntegrityViolationException e) {
			if (violates(e, NO_OVERLAP_CONSTRAINT)) {
				throw new SlotUnavailableException();
			}
			throw e;
		}
		catch (CannotAcquireLockException e) {
			// Two transactions inserting overlapping appointments can each wait for the other's
			// uncommitted row. PostgreSQL then aborts one of them with a deadlock error and the
			// other one gets the slot, so this request lost the race like any other.
			if (e.getMostSpecificCause() instanceof SQLException sql
					&& DEADLOCK_SQL_STATE.equals(sql.getSQLState())) {
				throw new SlotUnavailableException();
			}
			throw e;
		}
	}

	@Override
	public List<AppointmentView> activeAppointments(UUID businessId, UUID staffId, Instant from, Instant to) {
		return appointments.findOverlapping(businessId, staffId, ACTIVE_STATUSES, from, to).stream()
				.map(Appointment::toView)
				.toList();
	}

	/**
	 * Cancels the appointment and, if it has not started yet, holds the freed slot for the
	 * waitlist. The hold and the AppointmentCancelled event are saved in the same transaction
	 * as the cancellation.
	 */
	@Transactional
	AppointmentView cancel(UUID businessId, UUID appointmentId) {
		Appointment appointment = findForCurrentUser(businessId, appointmentId);
		Instant now = clock.instant();
		appointment.cancel(now);

		UUID holdId = null;
		if (appointment.startsAfter(now)) {
			// Hibernate runs inserts before updates when it flushes. Without this flush the hold
			// would be inserted while the old row is still BOOKED and break appointment_no_overlap.
			appointments.flush();
			holdId = appointments.save(appointment.holdFreedSlot()).toView().id();
		}
		events.publishEvent(appointment.cancelledEvent(holdId));
		return appointment.toView();
	}

	@Override
	@Transactional
	public void releaseHold(UUID businessId, UUID holdId) {
		find(businessId, holdId).release();
	}

	@Override
	@Transactional
	public void confirmHold(UUID businessId, UUID holdId, UUID customerId) {
		find(businessId, holdId).confirm(customerId);
	}

	/**
	 * The appointment must start on the 15-minute grid and fit completely inside one working
	 * interval, both evaluated in the business's local time (ADR 0004).
	 */
	private static void checkGridAndWorkingHours(ZoneId zone, Instant start, Instant end,
			List<WorkingInterval> workingHours) {
		LocalDateTime localStart = LocalDateTime.ofInstant(start, zone);
		LocalDateTime localEnd = LocalDateTime.ofInstant(end, zone);

		if (localStart.getMinute() % SLOT_STEP_MINUTES != 0 || localStart.getSecond() != 0
				|| localStart.getNano() != 0) {
			throw new BookingRejectedException("Appointments start every " + SLOT_STEP_MINUTES + " minutes");
		}

		boolean fits = localStart.toLocalDate().equals(localEnd.toLocalDate()) && workingHours.stream()
				.anyMatch(interval -> interval.dayOfWeek() == localStart.getDayOfWeek()
						&& !localStart.toLocalTime().isBefore(interval.start())
						&& !localEnd.toLocalTime().isAfter(interval.end()));
		if (!fits) {
			throw new BookingRejectedException("Outside the staff member's working hours");
		}
	}

	private static boolean violates(DataIntegrityViolationException e, String constraint) {
		return e.getCause() instanceof ConstraintViolationException cve
				&& constraint.equals(cve.getConstraintName());
	}

	/**
	 * Only the appointment's customer and the business's owner may see or cancel it. For anyone
	 * else it does not exist, so that guessing ids reveals nothing about other people's bookings.
	 */
	private Appointment findForCurrentUser(UUID businessId, UUID appointmentId) {
		UUID userId = identity.currentUserId();
		Appointment appointment = find(businessId, appointmentId);
		if (!userId.equals(appointment.customerId()) && !identity.isOwner(businessId)) {
			throw new AppointmentNotFoundException(appointmentId);
		}
		return appointment;
	}

	private Appointment find(UUID businessId, UUID appointmentId) {
		return appointments.findByIdAndBusinessId(appointmentId, businessId)
				.orElseThrow(() -> new AppointmentNotFoundException(appointmentId));
	}

}
