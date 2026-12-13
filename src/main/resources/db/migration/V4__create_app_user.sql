-- Таблица пользователей. Пароль хранится только хэшем (BCrypt), из хэша пароль не получить.
CREATE TABLE app_user (
    id            uuid PRIMARY KEY,
    username      text NOT NULL UNIQUE,
    password_hash text NOT NULL,
    role          text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT app_user_username_format CHECK (username ~ '^[a-z0-9._-]{3,32}$'),
    CONSTRAINT app_user_role_known CHECK (role IN ('USER', 'LAB_TECHNICIAN', 'CHIEF_PHYSICIAN'))
);
