INSERT INTO platforms (id, code) VALUES
    (1, 'ANDROID'),
    (2, 'IOS');

INSERT INTO roles (id, code) VALUES
    (1, 'STUDENT'),
    (2, 'TEACHER');

INSERT INTO push_providers (id, name) VALUES
    (1, 'PUSHY');

INSERT INTO alarm_categories (id, name, message, threat_level, system_code) VALUES
    (1, 'Alarm testowy (system 1)', 'Alarm testowy — to tylko próba.', 0, 'SCHOOL_TEST');
