-- Spring Modulith's event publication registry (JDBC, schema v2). An event is stored here in
-- the same transaction as the change that caused it and marked completed once its listener
-- has run, so a crash in between does not lose it. Copied from the
-- spring-modulith-events-jdbc 2.1 PostgreSQL schema; Flyway owns it instead of Modulith.
CREATE TABLE event_publication (
    id                     uuid        PRIMARY KEY,
    listener_id            text        NOT NULL,
    event_type             text        NOT NULL,
    serialized_event       text        NOT NULL,
    publication_date       timestamptz NOT NULL,
    completion_date        timestamptz,
    status                 text,
    completion_attempts    int,
    last_resubmission_date timestamptz
);

CREATE INDEX event_publication_serialized_event_hash_idx
    ON event_publication USING hash (serialized_event);
CREATE INDEX event_publication_by_completion_date_idx
    ON event_publication (completion_date);
