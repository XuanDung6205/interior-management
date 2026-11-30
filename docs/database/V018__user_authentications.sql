-- Move local credentials into an authentication-method table without changing user IDs.
CREATE TABLE IF NOT EXISTS user_authentications (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    provider VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_user_id VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    password_hash VARCHAR(255),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_user_auth_provider_identity UNIQUE(provider,provider_user_id),
    CONSTRAINT uq_user_auth_user_provider UNIQUE(user_id,provider),
    CONSTRAINT ck_user_auth_password CHECK (
        (provider='LOCAL' AND password_hash IS NOT NULL) OR
        (provider<>'LOCAL' AND password_hash IS NULL)
    ),
    CONSTRAINT fk_user_auth_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Preserve existing encoded hashes exactly; no password is ever decoded or re-hashed.
INSERT IGNORE INTO user_authentications(user_id,provider,provider_user_id,password_hash,created_at,updated_at)
SELECT id,'LOCAL',CAST(id AS CHAR),password_hash,created_at,updated_at
FROM users;
