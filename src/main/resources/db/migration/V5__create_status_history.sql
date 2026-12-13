-- История статусов: что, когда и кто. Приложение только добавляет строки.
CREATE TABLE blood_unit_status_history (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    unit_id     uuid NOT NULL REFERENCES blood_unit (id) ON DELETE CASCADE,
    from_status text,
    to_status   text NOT NULL,
    changed_at  timestamptz NOT NULL DEFAULT now(),
    changed_by  text,
    migrated    boolean NOT NULL DEFAULT false,
    CONSTRAINT history_from_status_known
        CHECK (from_status IS NULL OR from_status IN ('COLLECTED', 'TESTED', 'RELEASED', 'ISSUED', 'DISCARDED')),
    CONSTRAINT history_to_status_known
        CHECK (to_status IN ('COLLECTED', 'TESTED', 'RELEASED', 'ISSUED', 'DISCARDED'))
);

CREATE INDEX history_unit_id ON blood_unit_status_history (unit_id);

-- Прошлые переходы старых пакетов неизвестны, поэтому не выдумываем их:
-- у каждого одна строка с текущим статусом и пометкой "перенесён при обновлении".
INSERT INTO blood_unit_status_history (unit_id, from_status, to_status, changed_by, migrated)
SELECT id, NULL, status, NULL, true FROM blood_unit;
