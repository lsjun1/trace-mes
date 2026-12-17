ALTER TABLE issue_ticket
    ADD COLUMN resolved_at timestamptz,
    ADD COLUMN revision integer NOT NULL DEFAULT 0;

CREATE INDEX audit_entity_time ON audit_log(entity_id, created_at DESC);

-- Historical rows without an audit event keep an unknown resolution time.
UPDATE issue_ticket t
SET resolved_at = (SELECT max(a.created_at) FROM audit_log a
                   WHERE a.entity_id = t.id AND a.action = 'ISSUE_RESOLVED')
WHERE t.state = 'RESOLVED';
