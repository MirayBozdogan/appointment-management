-- For the signed-in customer's own lists (GET /api/me/waitlist and /api/me/offers).
-- appointment.customer_id already has an index (V5).
CREATE INDEX waitlist_entry_customer_idx ON waitlist_entry (customer_id, created_at);

-- offer_hold_entry_unique starts with hold_appointment_id, so it does not serve lookups by entry.
CREATE INDEX offer_waitlist_entry_idx ON offer (waitlist_entry_id);
