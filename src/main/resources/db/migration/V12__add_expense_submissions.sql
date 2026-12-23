ALTER TABLE expense ADD sync_id VARCHAR(36);

CREATE TABLE expense_submission (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    sync_id VARCHAR(36) NOT NULL,
    expense_id BIGINT NOT NULL,
    CONSTRAINT uq_expense_submission_owner_sync UNIQUE (owner_id, sync_id)
);
