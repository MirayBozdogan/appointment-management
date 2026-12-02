CREATE TABLE waitlist_entry (
    id                 uuid        PRIMARY KEY,
    business_id        uuid        NOT NULL REFERENCES business (id),
    -- Temporary: sent by the client until authentication exists (same as appointment.customer_id).
    customer_id        uuid        NOT NULL,
    service_id         uuid        NOT NULL REFERENCES service (id),
    -- NULL means any staff member who performs the service.
    preferred_staff_id uuid        REFERENCES staff_member (id),
    desired_from       timestamptz NOT NULL,
    desired_to         timestamptz NOT NULL,
    -- Derived and used for matching a freed slot (desired_window @> period), see ADR 0005.
    desired_window     tstzrange   GENERATED ALWAYS AS (tstzrange(desired_from, desired_to, '[)')) STORED,
    status             text        NOT NULL CHECK (status IN ('ACTIVE', 'FULFILLED', 'CANCELLED')),
    version            bigint      NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    cancelled_at       timestamptz,

    CHECK (desired_from < desired_to)
);

-- A customer waits at most once per service in a business.
CREATE UNIQUE INDEX waitlist_entry_one_active_idx
    ON waitlist_entry (business_id, customer_id, service_id)
    WHERE status = 'ACTIVE';

-- Matching takes the oldest active entry for a service first.
CREATE INDEX waitlist_entry_matching_idx
    ON waitlist_entry (business_id, service_id, created_at)
    WHERE status = 'ACTIVE';
