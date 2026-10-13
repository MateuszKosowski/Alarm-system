CREATE TABLE push_endpoints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL,
    provider_id SMALLINT NOT NULL,
    token TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT push_endpoints_device_fk FOREIGN KEY (device_id) REFERENCES devices (id),
    CONSTRAINT push_endpoints_provider_fk FOREIGN KEY (provider_id) REFERENCES push_providers (id),
    CONSTRAINT push_endpoints_provider_token_unique UNIQUE (provider_id, token),
    CONSTRAINT push_endpoints_token_not_blank CHECK (btrim(token) <> '')
);

CREATE INDEX push_endpoints_device_id_idx ON push_endpoints (device_id);
