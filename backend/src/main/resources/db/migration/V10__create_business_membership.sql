-- Who may manage a business. Customers have no row here; they can book at any business.
CREATE TABLE business_membership (
    user_id     uuid        NOT NULL REFERENCES users (id),
    business_id uuid        NOT NULL REFERENCES business (id),
    role        text        NOT NULL CHECK (role IN ('OWNER', 'STAFF')),
    created_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, business_id)
);

-- The primary key serves lookups by user; this one serves lookups by business.
CREATE INDEX business_membership_business_idx ON business_membership (business_id);
