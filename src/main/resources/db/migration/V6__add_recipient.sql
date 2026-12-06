-- Получатель пакета и то, кто и когда его назначил. У старых пакетов получателя нет.
ALTER TABLE blood_unit ADD COLUMN recipient_id uuid REFERENCES app_user (id);
ALTER TABLE blood_unit ADD COLUMN recipient_assigned_by text;
ALTER TABLE blood_unit ADD COLUMN recipient_assigned_at timestamptz;

-- либо получатель не назначен совсем, либо заполнены все три колонки
ALTER TABLE blood_unit ADD CONSTRAINT blood_unit_recipient_complete CHECK (
    (recipient_id IS NULL AND recipient_assigned_by IS NULL AND recipient_assigned_at IS NULL)
    OR (recipient_id IS NOT NULL AND recipient_assigned_by IS NOT NULL AND recipient_assigned_at IS NOT NULL)
);

CREATE INDEX blood_unit_recipient_id ON blood_unit (recipient_id);
