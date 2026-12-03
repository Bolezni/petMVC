ALTER TABLE questionnaire_entity
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN specialist_id BIGINT REFERENCES user_entity(id),
    ADD COLUMN submitted_at TIMESTAMP,
    ADD COLUMN taken_at TIMESTAMP;

CREATE INDEX idx_questionnaire_status ON questionnaire_entity(status);
CREATE INDEX idx_questionnaire_specialist ON questionnaire_entity(specialist_id);