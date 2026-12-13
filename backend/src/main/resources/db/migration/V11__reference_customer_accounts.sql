-- Customers are now the signed-in users (ADR 0006) instead of any id sent by the client, so
-- customer ids must belong to an account. This replaces the "temporary" notes in V5 and V6.
-- A database that still holds made-up customer ids from before cannot take these constraints;
-- local development databases are reset with `docker compose down -v`.
ALTER TABLE appointment
    ADD CONSTRAINT appointment_customer_fk FOREIGN KEY (customer_id) REFERENCES users (id);

ALTER TABLE waitlist_entry
    ADD CONSTRAINT waitlist_entry_customer_fk FOREIGN KEY (customer_id) REFERENCES users (id);
