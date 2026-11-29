CREATE TABLE IF NOT EXISTS network_interval_usage (
    id                   INTEGER PRIMARY KEY,
    interface_name       TEXT NOT NULL CHECK (length(trim(interface_name)) > 0),
    rx_bytes_delta       INTEGER NOT NULL CHECK (rx_bytes_delta >= 0),
    tx_bytes_delta       INTEGER NOT NULL CHECK (tx_bytes_delta >= 0),
    duration_seconds     REAL NOT NULL CHECK (duration_seconds > 0),
    recorded_at_epoch_ms INTEGER NOT NULL,
    connection_name      TEXT
);

CREATE TABLE IF NOT EXISTS network_app_usage (
    id                    INTEGER PRIMARY KEY AUTOINCREMENT,
    connection_name       TEXT NOT NULL,
    app_name              TEXT NOT NULL,
    app_category          TEXT NOT NULL,
    period_type           TEXT NOT NULL,
    period_key            TEXT NOT NULL,
    rx_bytes              INTEGER NOT NULL,
    tx_bytes              INTEGER NOT NULL,
    total_bytes           INTEGER NOT NULL,
    last_updated_epoch_ms INTEGER NOT NULL,
    UNIQUE(connection_name, app_name, period_type, period_key)
);
