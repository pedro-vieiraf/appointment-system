CREATE TABLE IF NOT EXISTS login_attempt_limits (
    client_address varchar(64) PRIMARY KEY,
    expires_at timestamptz NOT NULL,
    attempt_count integer NOT NULL
)
^^^
