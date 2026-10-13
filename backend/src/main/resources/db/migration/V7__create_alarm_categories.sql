CREATE TABLE alarm_categories (
    id SMALLINT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    message TEXT NOT NULL,
    threat_level SMALLINT NOT NULL,

    CONSTRAINT alarm_categories_name_unique UNIQUE (name),
    CONSTRAINT alarm_categories_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT alarm_categories_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT alarm_categories_threat_level_range CHECK (threat_level BETWEEN 0 AND 3)
);
