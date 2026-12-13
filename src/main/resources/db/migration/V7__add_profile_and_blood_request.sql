-- Данные человека из регистрации. У старых аккаунтов и у главврача их нет, поэтому колонки необязательные.
ALTER TABLE app_user ADD COLUMN full_name text;
ALTER TABLE app_user ADD COLUMN iin text;
ALTER TABLE app_user ADD COLUMN phone text;
ALTER TABLE app_user ADD COLUMN email text;

ALTER TABLE app_user ADD CONSTRAINT app_user_iin_format CHECK (iin ~ '^[0-9]{12}$');
-- двух людей с одним ИИН или одной почтой быть не может. Пустые значения (NULL) друг другу не мешают
ALTER TABLE app_user ADD CONSTRAINT app_user_iin_unique UNIQUE (iin);
ALTER TABLE app_user ADD CONSTRAINT app_user_email_unique UNIQUE (email);

-- Заявки на кровь
CREATE TABLE blood_request (
    id          uuid PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    blood_group text NOT NULL,
    rh_factor   text NOT NULL,
    hospital    text NOT NULL,
    comment     text,
    status      text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    decided_by  text,
    decided_at  timestamptz,
    CONSTRAINT blood_request_group_known CHECK (blood_group IN ('O', 'A', 'B', 'AB')),
    CONSTRAINT blood_request_rh_known CHECK (rh_factor IN ('POSITIVE', 'NEGATIVE')),
    CONSTRAINT blood_request_status_known CHECK (status IN ('NEW', 'APPROVED', 'REJECTED')),
    -- у новой заявки решения нет, у решённой записано, кто и когда решил
    CONSTRAINT blood_request_decision_complete CHECK (
        (status = 'NEW' AND decided_by IS NULL AND decided_at IS NULL)
        OR (status <> 'NEW' AND decided_by IS NOT NULL AND decided_at IS NOT NULL))
);

CREATE INDEX blood_request_user_id ON blood_request (user_id);
