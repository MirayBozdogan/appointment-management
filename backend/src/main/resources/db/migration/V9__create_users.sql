CREATE TABLE users (
    id            uuid        PRIMARY KEY,
    -- Stored in lower case (the application normalises it before saving).
    email         text        NOT NULL,
    -- BCrypt hash with its Spring Security prefix, for example {bcrypt}$2a$10$...
    password_hash text        NOT NULL,
    full_name     text        NOT NULL,
    phone         text,
    created_at    timestamptz NOT NULL DEFAULT now()
);

-- One account per email address, whatever its case.
CREATE UNIQUE INDEX users_email_unique_idx ON users (lower(email));
