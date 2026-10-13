CREATE TABLE persons (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT persons_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT persons_id_school_unique UNIQUE (id, school_id),
    CONSTRAINT persons_first_name_valid CHECK (btrim(first_name) <> '' AND first_name !~ '[[:cntrl:]]'),
    CONSTRAINT persons_last_name_valid CHECK (btrim(last_name) <> '' AND last_name !~ '[[:cntrl:]]')
);

CREATE INDEX persons_school_id_idx ON persons (school_id);

CREATE TABLE devices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    platform_id SMALLINT NOT NULL,
    role_id SMALLINT NOT NULL DEFAULT 1,
    person_id UUID,
    api_token_hash VARCHAR(64), -- NULL allows the installation's API token to be revoked.
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT devices_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT devices_platform_fk FOREIGN KEY (platform_id) REFERENCES platforms (id),
    CONSTRAINT devices_role_fk FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT devices_person_school_fk FOREIGN KEY (person_id, school_id) REFERENCES persons (id, school_id),
    -- The role seed in V2 assigns ID 2 to TEACHER.
    CONSTRAINT devices_teacher_person_required CHECK (role_id <> 2 OR person_id IS NOT NULL),
    CONSTRAINT devices_api_token_hash_unique UNIQUE (api_token_hash),
    CONSTRAINT devices_api_token_hash_format CHECK (api_token_hash IS NULL OR api_token_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX devices_school_id_idx ON devices (school_id);
CREATE INDEX devices_person_id_idx ON devices (person_id);
