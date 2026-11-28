CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_password_reset_token_hash UNIQUE(token_hash),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
    KEY idx_password_reset_user_created(user_id,created_at),
    KEY idx_password_reset_expiry(expires_at)
) ENGINE=InnoDB;
