-- Восстановление исходного состояния только выделенной тестовой БД.
-- После успешного выполнения заново выполнить db/seed.sql.
-- Рабочая база water_quality не изменяется: проверка имени выполняется до удаления.
BEGIN;
DO $$
BEGIN
    IF current_database() <> 'water_quality_test' THEN
        RAISE EXCEPTION 'Разрешено только для базы water_quality_test';
    END IF;
END;
$$;
ALTER TABLE notice DROP CONSTRAINT IF EXISTS test_reject_notice;
TRUNCATE TABLE notice, decision, measurement_result, water_sample,
    standard, quality_indicator, control, employee RESTART IDENTITY;
COMMIT;
