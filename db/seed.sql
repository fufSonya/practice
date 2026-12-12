-- Начальные данные. Выполнять после schema.sql один раз на пустых таблицах.
-- Значения нормативов условные; это учебный пример из КТ2 и КТ3.
BEGIN;

INSERT INTO employee (employee_id, full_name, position) VALUES
    (101, 'Ответственный сотрудник (учебный пример)', 'Ответственный специалист'),
    (102, 'Лабораторный сотрудник (учебный пример)', 'Лаборант'),
    (103, 'Оператор (учебный пример)', 'Оператор');

INSERT INTO quality_indicator (indicator_id, indicator_name, unit, description) VALUES
    (1, 'pH', 'ед. pH', 'Водородный показатель'),
    (2, 'Мутность', 'условные ед.', 'Учебный показатель мутности');

INSERT INTO standard (standard_id, indicator_id, min_value, max_value, valid_from, valid_to) VALUES
    (1, 1, 6.0, 9.0, DATE '2026-01-01', NULL),
    (2, 2, 0.0, 2.0, DATE '2026-01-01', NULL),
    (3, 1, 6.0, 9.0, DATE '2025-01-01', DATE '2025-12-31');

INSERT INTO control (control_id, control_date, control_location, operator_id) VALUES
    (1, DATE '2026-10-20', 'Выход сооружений водоподготовки', 103),
    (2, DATE '2026-10-20', 'Выход сооружений водоподготовки', 103),
    (3, DATE '2026-10-20', 'Выход сооружений водоподготовки', 103),
    (4, DATE '2026-10-20', 'Выход сооружений водоподготовки', 103);

INSERT INTO water_sample (sample_id, control_id, lab_employee_id, sampling_date, sampling_location) VALUES
    (1, 1, 102, DATE '2026-10-20', 'Точка 1'),
    (2, 1, 102, DATE '2026-10-20', 'Точка 2'),
    (3, 2, 102, DATE '2026-10-20', 'Точка 1'),
    (4, 2, 102, DATE '2026-10-20', 'Точка 2'),
    (5, 3, 102, DATE '2026-10-20', 'Точка 1'),
    (6, 3, 102, DATE '2026-10-20', 'Точка 2');

-- Контроль 1: исходные демонстрационные данные КТ3, два повторных отклонения.
-- Контроль 2: граничные значения, все показатели в норме.
-- Контроль 3: одно отклонение, повторных нет.
-- Контроль 4: незавершённая регистрация без проб; проверка полноты должна отказать.
INSERT INTO measurement_result (result_id, sample_id, standard_id, measured_value, measurement_date) VALUES
    (1, 1, 1, 7.2, DATE '2026-10-20'),
    (2, 1, 2, 2.2, DATE '2026-10-20'),
    (3, 2, 1, 8.1, DATE '2026-10-20'),
    (4, 2, 2, 2.5, DATE '2026-10-20'),
    (5, 3, 1, 6.0, DATE '2026-10-20'),
    (6, 3, 2, 0.0, DATE '2026-10-20'),
    (7, 4, 1, 9.0, DATE '2026-10-20'),
    (8, 4, 2, 2.0, DATE '2026-10-20'),
    (9, 5, 1, 7.0, DATE '2026-10-20'),
    (10, 5, 2, 2.4, DATE '2026-10-20'),
    (11, 6, 1, 7.5, DATE '2026-10-20'),
    (12, 6, 2, 1.2, DATE '2026-10-20');

-- Сдвиг последовательностей после вставки явных идентификаторов.
SELECT setval(pg_get_serial_sequence('employee', 'employee_id'), (SELECT max(employee_id) FROM employee));
SELECT setval(pg_get_serial_sequence('quality_indicator', 'indicator_id'), (SELECT max(indicator_id) FROM quality_indicator));
SELECT setval(pg_get_serial_sequence('standard', 'standard_id'), (SELECT max(standard_id) FROM standard));
SELECT setval(pg_get_serial_sequence('control', 'control_id'), (SELECT max(control_id) FROM control));
SELECT setval(pg_get_serial_sequence('water_sample', 'sample_id'), (SELECT max(sample_id) FROM water_sample));
SELECT setval(pg_get_serial_sequence('measurement_result', 'result_id'), (SELECT max(result_id) FROM measurement_result));

-- decision и notice остаются пустыми до выполнения контроля Java-программой.
COMMIT;
