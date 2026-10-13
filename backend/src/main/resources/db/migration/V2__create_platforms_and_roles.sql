CREATE TABLE platforms (
    id SMALLINT PRIMARY KEY,
    code VARCHAR(32) NOT NULL,

    CONSTRAINT platforms_code_unique UNIQUE (code),
    CONSTRAINT platforms_code_not_blank CHECK (btrim(code) <> '')
);

CREATE TABLE roles (
    id SMALLINT PRIMARY KEY,
    code VARCHAR(32) NOT NULL,

    CONSTRAINT roles_code_unique UNIQUE (code),
    CONSTRAINT roles_code_not_blank CHECK (btrim(code) <> '')
);

INSERT INTO platforms (id, code) VALUES
    (1, 'ANDROID'),
    (2, 'IOS');

INSERT INTO roles (id, code) VALUES
    (1, 'STUDENT'),
    (2, 'TEACHER');
