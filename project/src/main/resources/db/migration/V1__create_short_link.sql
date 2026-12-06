CREATE TABLE short_link (
    id BIGINT NOT NULL AUTO_INCREMENT,
    short_uri VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    origin_url VARCHAR(1024) NOT NULL,
    gid VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_short_link_short_uri (short_uri)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
