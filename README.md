# appointment-management

[![CI](https://github.com/MirayBozdogan/appointment-management/actions/workflows/ci.yml/badge.svg)](https://github.com/MirayBozdogan/appointment-management/actions/workflows/ci.yml)

Appointment scheduling for small service businesses (barbers, clinics, studios), with a
**waitlist that automatically fills cancelled slots**.

When an appointment is cancelled, the freed slot is offered to the first matching customer on
the waitlist for a limited time. If they decline or the offer expires, it moves on to the next
customer. The slot is never given to two people, and pending offers survive application
restarts.

> **Status:** early development. The design is documented below and implementation is in progress.

## Why this project is interesting

Most booking apps are CRUD. This one focuses on the parts that are easy to get wrong:

- **No double booking under concurrency.** Overlapping appointments for the same staff member
  are rejected by a PostgreSQL exclusion constraint, not only by application code.
  See [ADR 0002](docs/adr/0002-db-level-double-booking-prevention.md).
- **Time-limited offers that survive restarts.** Offer deadlines are stored in the database and
  processed by a lock-safe scheduler. In-memory timers are never the source of truth.
  See [ADR 0003](docs/adr/0003-durable-offer-expiry.md).
- **Atomic offer acceptance.** Accepting an offer and expiring it can never both succeed.
- **Multi-tenant isolation.** Users of one business cannot read another business's data.
- **Time zones done right.** Working hours are stored in the business's local time and
  appointments are stored as UTC instants. See [ADR 0004](docs/adr/0004-time-zone-handling.md).

## Tech stack

| Area      | Choice                                                   |
|-----------|----------------------------------------------------------|
| Backend   | Java 21, Spring Boot 4, Spring Modulith, Spring Security |
| Database  | PostgreSQL 18, Flyway                                    |
| Frontend  | Next.js, TypeScript                                      |
| Testing   | JUnit 5, Spring Boot Test, Testcontainers                |
| CI        | GitHub Actions                                           |
| Later     | RabbitMQ (transactional outbox), Docker images           |

## Running locally

You need Java 21 and a running Docker (for example Docker Desktop). Commands are run from the
repository root.

```bash
cd backend
./mvnw spring-boot:run
```

On startup Spring Boot starts PostgreSQL from `backend/compose.yaml` (on port 5433), Flyway
creates the schema, and the API listens on `http://localhost:8080`
(`curl localhost:8080/actuator/health` returns `UP`). Stopping the application also stops the
database. Its data is kept in a Docker volume; `docker compose down -v` in `backend/` deletes it.

Run all tests. They start their own PostgreSQL with Testcontainers, so Docker is needed here too:

```bash
cd backend
./mvnw verify
```

### Try the waitlist

Run these in a second terminal while the application is running. They use `curl` and `jq`.
Everyone signs up and logs in: the owner sets up the business, Ali books a haircut and Zeynep
waits for a morning slot. Access tokens are valid for an hour.

```bash
API=http://localhost:8080/api/businesses
JSON='Content-Type: application/json'
DAY=2027-01-05   # any future Tuesday

# Signs up a user (answers 409 if they already exist) and prints their Authorization header
login() {
  local body="{\"email\": \"$1\", \"password\": \"demo-password\", \"fullName\": \"$1\"}"
  curl -s -o /dev/null -X POST http://localhost:8080/api/auth/register -H "$JSON" -d "$body"
  local token=$(curl -s -X POST http://localhost:8080/api/auth/login -H "$JSON" -d "$body" | jq -r .accessToken)
  echo "Authorization: Bearer $token"
}
OWNER=$(login owner@example.com)
ALI=$(login ali@example.com)
ZEYNEP=$(login zeynep@example.com)

BUSINESS=$(curl -s -X POST $API -H "$JSON" -H "$OWNER" \
  -d '{"name": "Demo Barber", "slug": "demo-barber", "timezone": "Europe/Istanbul"}' | jq -r .id)
SERVICE=$(curl -s -X POST $API/$BUSINESS/services -H "$JSON" -H "$OWNER" \
  -d '{"name": "Haircut", "durationMinutes": 30, "priceCents": 50000}' | jq -r .id)
STAFF=$(curl -s -X POST $API/$BUSINESS/staff -H "$JSON" -H "$OWNER" \
  -d '{"displayName": "Ayse"}' | jq -r .id)
curl -s -X PUT $API/$BUSINESS/staff/$STAFF/services -H "$JSON" -H "$OWNER" \
  -d "{\"serviceIds\": [\"$SERVICE\"]}" | jq
curl -s -X PUT $API/$BUSINESS/staff/$STAFF/working-hours -H "$JSON" -H "$OWNER" \
  -d '{"intervals": [{"dayOfWeek": "TUESDAY", "start": "09:00", "end": "17:00"}]}' | jq

# Free start times on that day, in the business's time zone
curl -s "$API/$BUSINESS/availability?staffId=$STAFF&serviceId=$SERVICE&date=$DAY" | jq

# Ali books 10:00, Zeynep joins the waitlist for that morning, then Ali cancels
APPOINTMENT=$(curl -s -X POST $API/$BUSINESS/appointments -H "$JSON" -H "$ALI" \
  -d "{\"staffId\": \"$STAFF\", \"serviceId\": \"$SERVICE\", \"startAt\": \"${DAY}T10:00:00+03:00\"}" | jq -r .id)
curl -s -X POST $API/$BUSINESS/waitlist -H "$JSON" -H "$ZEYNEP" \
  -d "{\"serviceId\": \"$SERVICE\", \"desiredFrom\": \"${DAY}T09:00:00+03:00\", \"desiredTo\": \"${DAY}T12:00:00+03:00\"}" | jq
curl -s -X POST $API/$BUSINESS/appointments/$APPOINTMENT/cancel -H "$ALI" | jq
```

The freed 10:00 slot is now held and offered to Zeynep for 15 minutes. She finds the offer,
with the slot it is for, in her own list and accepts it:

```bash
curl -s http://localhost:8080/api/me/offers -H "$ZEYNEP" | jq
OFFER=$(curl -s http://localhost:8080/api/me/offers -H "$ZEYNEP" | jq -r '.[] | select(.status == "PENDING") | .id')
curl -s -X POST $API/$BUSINESS/offers/$OFFER/accept -H "$ZEYNEP" | jq
curl -s http://localhost:8080/api/me/appointments -H "$ZEYNEP" | jq
```

The appointment that held the slot is now `BOOKED` for Zeynep. Running the script a second
time fails when it creates the business, because the slug `demo-barber` is taken; use another
slug, or delete the data with `docker compose down -v` in `backend/`. Do the same once if the
application does not start after an update: a database from before customers had to sign in
holds made-up customer ids that the new schema rejects.

## Documentation

- [Architecture and module boundaries](docs/architecture.md)
- [Data model and state machines](docs/data-model.md)
- [Architecture Decision Records](docs/adr/)

## Roadmap

- [x] Requirements, data model and module boundaries
- [x] Spring Boot + PostgreSQL + Flyway foundation, CI
- [x] Businesses, services, staff and working hours
- [x] Availability and booking with database-level conflict prevention
- [x] Cancellation, waitlist and time-limited offers
- [x] Authentication (JWT), business owners and access to one's own bookings
- [ ] Staff accounts (`STAFF` role)
- [ ] Next.js customer booking flow and business dashboard
- [ ] Notifications via RabbitMQ with a transactional outbox
- [ ] Docker images and deployment
