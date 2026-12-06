ALTER TABLE short_link
    ADD COLUMN created_type TINYINT NOT NULL DEFAULT 0,
    ADD COLUMN valid_date_type TINYINT NOT NULL DEFAULT 0,
    ADD COLUMN valid_date DATETIME NULL,
    ADD COLUMN description VARCHAR(1024) NULL,
    DROP INDEX idx_short_link_gid,
    ADD INDEX idx_short_link_gid_created_at_id (gid, created_at, id);
