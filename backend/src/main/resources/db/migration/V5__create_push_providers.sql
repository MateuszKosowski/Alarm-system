CREATE TABLE push_providers (
    id SMALLINT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,

    CONSTRAINT push_providers_name_unique UNIQUE (name),
    CONSTRAINT push_providers_name_not_blank CHECK (btrim(name) <> '')
);
