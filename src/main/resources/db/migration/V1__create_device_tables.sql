-- Câmeras conhecidas pela plataforma, com o último sinal de vida e um ponteiro para o
-- relatório de saúde mais recente (estado atual mantido por upsert).
CREATE TABLE device (
    device_id                  VARCHAR(64) PRIMARY KEY,
    vehicle_id                 VARCHAR(64),
    first_seen_at              TIMESTAMPTZ NOT NULL,
    last_seen_at               TIMESTAMPTZ NOT NULL,
    current_health_report_id   UUID,
    current_health_reported_at TIMESTAMPTZ
);

CREATE INDEX idx_device_last_seen ON device (last_seen_at);

-- Eventos de segurança (comportamento de direção). Só recebem INSERT; a chave primária
-- event_id, gerada pela câmera, torna a gravação idempotente.
CREATE TABLE safety_event (
    event_id      UUID PRIMARY KEY,
    device_id     VARCHAR(64)      NOT NULL REFERENCES device (device_id),
    vehicle_id    VARCHAR(64),
    category      VARCHAR(32)      NOT NULL,
    severity      VARCHAR(16)      NOT NULL,
    speed_kmh     DOUBLE PRECISION,
    latitude      DOUBLE PRECISION,
    longitude     DOUBLE PRECISION,
    video_clip_id VARCHAR(128),
    occurred_at   TIMESTAMPTZ      NOT NULL,
    received_at   TIMESTAMPTZ      NOT NULL,
    stored_at     TIMESTAMPTZ      NOT NULL DEFAULT now()
);

CREATE INDEX idx_safety_event_device_time ON safety_event (device_id, occurred_at DESC);
CREATE INDEX idx_safety_event_time ON safety_event (occurred_at);

-- Histórico de relatórios de saúde (série temporal por câmera). Status e problemas são
-- calculados na gravação para permitir filtros em SQL (ex.: 'SD_CARD_FAILED' = ANY(issues)).
CREATE TABLE health_report (
    event_id             UUID PRIMARY KEY,
    device_id            VARCHAR(64)      NOT NULL REFERENCES device (device_id),
    status               VARCHAR(16)      NOT NULL,
    issues               TEXT[]           NOT NULL DEFAULT '{}',
    sd_card_status       VARCHAR(16)      NOT NULL,
    sd_card_used_percent SMALLINT,
    network_type         VARCHAR(16)      NOT NULL,
    signal_dbm           SMALLINT,
    temperature_celsius  DOUBLE PRECISION,
    firmware_version     VARCHAR(32),
    occurred_at          TIMESTAMPTZ      NOT NULL,
    received_at          TIMESTAMPTZ      NOT NULL,
    stored_at            TIMESTAMPTZ      NOT NULL DEFAULT now()
);

CREATE INDEX idx_health_report_device_time ON health_report (device_id, occurred_at DESC);

ALTER TABLE device
    ADD CONSTRAINT fk_device_current_health_report
        FOREIGN KEY (current_health_report_id) REFERENCES health_report (event_id);
