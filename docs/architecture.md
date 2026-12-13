# Architecture

The backend is a **modular monolith**: a single Spring Boot application whose packages are split
into modules with explicit boundaries, verified by Spring Modulith tests.
See [ADR 0001](adr/0001-modular-monolith.md) for why this is not a set of microservices.

Base package: `io.github.miraybozdogan.appointments`

## Modules

| Module         | Responsibility                                                         |
|----------------|------------------------------------------------------------------------|
| `identity`     | Users, authentication (JWT), business memberships and roles            |
| `business`     | Businesses and their settings (time zone, offer duration)              |
| `catalog`      | Services a business offers (name, duration, price)                     |
| `staff`        | Staff members, which services they perform, working hours, time off    |
| `availability` | Computes free slots from working hours, time off and bookings (no tables) |
| `booking`      | Appointments, slot holds, the no-overlap rule, cancellation            |
| `waitlist`     | Waitlist entries, offers, offer expiry                                 |
| `notification` | In-app notifications; later published to RabbitMQ through an outbox    |

Each module exposes a small public API (a service interface and DTOs in the module's root
package). Everything else lives in an `internal` sub-package and is not accessible to other
modules.

## Dependencies

Arrows point from a module to the modules it calls. There are no cycles.

```mermaid
flowchart LR
    business --> identity
    catalog --> business
    catalog --> identity
    staff --> business
    staff --> identity
    staff --> catalog
    booking --> staff
    booking --> catalog
    booking --> business
    booking --> identity
    availability --> staff
    availability --> booking
    availability --> catalog
    availability --> business
    waitlist --> booking
    waitlist --> business
    waitlist --> catalog
    waitlist --> staff
    waitlist --> identity
    booking -. AppointmentCancelled .-> waitlist
    booking -. events .-> notification
    waitlist -. events .-> notification
```

Dashed arrows are **domain events**, not calls. `booking` publishes `AppointmentCancelled`
without knowing that a waitlist exists. `waitlist` listens and starts the offer chain.
Events are recorded in Spring Modulith's event publication table in the same transaction
as the change that caused them, so a crash between "commit" and "handle event" does not
lose the event.

## Main flow: a cancelled slot is offered to the waitlist

```mermaid
sequenceDiagram
    actor C1 as Customer A
    actor C2 as Customer B (waitlisted)
    participant B as booking
    participant W as waitlist
    participant N as notification

    C1->>B: cancel appointment
    B->>B: status BOOKED → CANCELLED, insert HELD row for same slot
    B-->>W: AppointmentCancelled (with hold id)
    W->>W: find first matching ACTIVE entry, create PENDING offer (expires_at)
    W-->>N: OfferCreated
    N-->>C2: "A slot opened up, accept within 15 min"
    C2->>W: accept offer
    W->>W: PENDING → ACCEPTED (only if not expired)
    W->>B: confirm hold for Customer B
    B->>B: HELD → BOOKED
```

If the customer declines or the offer expires, the waitlist moves on to the next matching
entry and the slot stays `HELD`. When no one is left, the hold is released and the slot
becomes bookable again.

- The `AppointmentCancelled` listener runs asynchronously after the cancellation commits, in
  its own transaction.
- The customer finds the offer in `GET /api/me/offers`. Each offer carries the slot it is for
  (business, service, staff member, start and end), because the held appointment belongs to
  no customer and only the business's owner can read it.
- Customers answer with `POST /api/businesses/{businessId}/offers/{offerId}/accept` or
  `.../decline`. Each answer is one conditional update on the offer row (ADR 0003).
- A scheduled job (`OfferExpiryScheduler`, every 5 seconds) locks overdue `PENDING` offers
  with `FOR UPDATE SKIP LOCKED`, marks them `EXPIRED` and offers each slot to the next entry
  in the same transaction.

## Cross-cutting rules

- **Authentication.** Clients send a JWT access token from `POST /api/auth/login`
  ([ADR 0006](adr/0006-jwt-access-tokens.md)). Reading a business, its services, staff,
  working hours and free slots needs no token. Services check permissions themselves through
  `IdentityApi`, before they change anything: creating a business needs a signed-in user, who
  becomes its `OWNER`, and changing its services, staff and working hours needs its owner.
  Booking and joining the waitlist need a signed-in user, who is the customer.
  No valid token gives 401, a signed-in user without permission gets 403.
- **Tenancy.** Business-scoped endpoints are under `/api/businesses/{businessId}/...`, and
  every query filters by `business_id`. An appointment can be seen and cancelled by its
  customer and by the business's owner; a waitlist entry or an offer only by its customer.
  For anyone else these answer 404, as if they did not exist, so ids reveal nothing.
  Customers list their own, across all businesses and newest first, at
  `GET /api/me/appointments`, `/api/me/waitlist` and `/api/me/offers`.
- **Owner's views.** `GET /api/me/businesses` lists the businesses the signed-in user owns.
  `GET /api/businesses/{businessId}/appointments?date=...` is the owner's day view: the
  appointments that overlap that day in the business's time zone, with the name and contact
  details of each customer. Customers find a business by its slug at
  `GET /api/businesses/by-slug/{slug}`, which needs no token.
- **Roles.** `CUSTOMER` (any signed-in user), `STAFF` and `OWNER` (per business, via
  `business_membership`).
- **Traceability.** Cancellation, offer creation, acceptance, decline and expiry are written to
  `audit_event`.
- **Time.** All instants are `timestamptz` in UTC. See [ADR 0004](adr/0004-time-zone-handling.md).
