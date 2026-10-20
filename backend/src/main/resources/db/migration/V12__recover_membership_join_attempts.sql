-- Recover a lost join response without storing a plaintext bearer or recovery credential.
-- The request is completed in the same transaction as the installation/person creation.
CREATE TABLE membership_join_attempts (
    request_id UUID PRIMARY KEY,
    recovery_token_hash VARCHAR(64) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    device_id UUID NOT NULL UNIQUE REFERENCES devices (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT membership_recovery_hash_valid CHECK (recovery_token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT membership_request_hash_valid CHECK (request_hash ~ '^[0-9a-f]{64}$')
);

-- Only an MFA-authenticated administrator can explicitly release a historical route.
-- A normal leave/rotation does not authorize another installation to take over a known token.
ALTER TABLE push_endpoints
    ADD COLUMN released_for_reassignment BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT push_endpoints_released_inactive CHECK (NOT released_for_reassignment OR NOT active),
    DROP CONSTRAINT push_endpoints_provider_token_unique;

CREATE UNIQUE INDEX push_endpoints_active_provider_token_unique
    ON push_endpoints (provider_id, token) WHERE active;

CREATE TABLE membership_push_route_releases (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices (id),
    administrator_username VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT membership_route_release_actor_valid CHECK (btrim(administrator_username) <> '')
);

CREATE INDEX membership_push_route_releases_device_idx
    ON membership_push_route_releases (device_id, created_at);
