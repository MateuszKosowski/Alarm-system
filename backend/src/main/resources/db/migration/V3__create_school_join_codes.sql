CREATE TABLE school_join_codes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    role_id SMALLINT NOT NULL DEFAULT 1,
    code VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,

    CONSTRAINT school_join_codes_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT school_join_codes_role_fk FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT school_join_codes_code_unique UNIQUE (code),
    CONSTRAINT school_join_codes_code_not_blank CHECK (btrim(code) <> ''),
    CONSTRAINT school_join_codes_expires_after_creation CHECK (expires_at IS NULL OR expires_at > created_at)
);

CREATE INDEX school_join_codes_school_id_idx ON school_join_codes (school_id);
