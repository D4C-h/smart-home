CREATE TABLE IF NOT EXISTS home_account (
    username VARCHAR(24) PRIMARY KEY,
    salt VARCHAR(32) NOT NULL,
    password_hash VARCHAR(64) NOT NULL,
    iterations INT NOT NULL
);
CREATE TABLE IF NOT EXISTS home_admin (username VARCHAR(24) PRIMARY KEY);
CREATE TABLE IF NOT EXISTS home_record (record_key VARCHAR(180) PRIMARY KEY, payload LONGTEXT NOT NULL);
CREATE TABLE IF NOT EXISTS temperature_sample (
    device_id VARCHAR(64) NOT NULL,
    sampled_at BIGINT NOT NULL,
    actual_temp DOUBLE NOT NULL,
    target_temp DOUBLE NOT NULL,
    PRIMARY KEY (device_id, sampled_at)
);
CREATE TABLE IF NOT EXISTS room_sample (
    room_id VARCHAR(64) NOT NULL,
    sampled_at BIGINT NOT NULL,
    indoor DOUBLE NOT NULL,
    humidity DOUBLE NOT NULL,
    lux INT NOT NULL,
    occupied BOOLEAN NOT NULL,
    PRIMARY KEY (room_id, sampled_at),
    INDEX room_sample_time (sampled_at)
);
