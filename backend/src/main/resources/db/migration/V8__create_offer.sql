CREATE TABLE offer (
    id                  uuid        PRIMARY KEY,
    waitlist_entry_id   uuid        NOT NULL REFERENCES waitlist_entry (id),
    -- The HELD appointment that reserves the offered slot.
    hold_appointment_id uuid        NOT NULL REFERENCES appointment (id),
    status              text        NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    offered_at          timestamptz NOT NULL,
    -- The only source of truth for the deadline (ADR 0003).
    expires_at          timestamptz NOT NULL,
    responded_at        timestamptz,

    CHECK (offered_at < expires_at),

    -- The same entry is never offered the same hold twice.
    CONSTRAINT offer_hold_entry_unique UNIQUE (hold_appointment_id, waitlist_entry_id)
);

-- A hold is offered to one customer at a time.
CREATE UNIQUE INDEX offer_one_pending_per_hold_idx
    ON offer (hold_appointment_id)
    WHERE status = 'PENDING';

-- For the expiry job.
CREATE INDEX offer_pending_expiry_idx
    ON offer (expires_at)
    WHERE status = 'PENDING';
