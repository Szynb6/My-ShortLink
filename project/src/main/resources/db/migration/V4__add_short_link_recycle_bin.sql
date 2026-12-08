ALTER TABLE short_link
    ADD COLUMN status TINYINT NOT NULL DEFAULT 0,
    ADD COLUMN recycled_at DATETIME(3) NULL,
    ADD CONSTRAINT chk_short_link_status CHECK (status IN (0, 1, 2)),
    DROP INDEX idx_short_link_gid_created_at_id,
    ADD INDEX idx_short_link_gid_status_created_at_id (gid, status, created_at, id);
