CREATE TABLE IF NOT EXISTS home_record (record_key VARCHAR(180) PRIMARY KEY, payload LONGTEXT NOT NULL);
CREATE TABLE IF NOT EXISTS temperature_sample (
    device_id VARCHAR(64) NOT NULL,
    sampled_at BIGINT NOT NULL,
    actual_temp DOUBLE NOT NULL,
    target_temp DOUBLE NOT NULL,
    PRIMARY KEY (device_id, sampled_at)
);
