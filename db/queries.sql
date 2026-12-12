-- Проверочные запросы. Только чтение данных; выполнять после seed.sql
-- и повторно после запуска Java-программы на следующем этапе.

-- 1. Количество записей после начальной загрузки.
SELECT 'employee' AS table_name, count(*) AS row_count FROM employee
UNION ALL SELECT 'control', count(*) FROM control
UNION ALL SELECT 'water_sample', count(*) FROM water_sample
UNION ALL SELECT 'quality_indicator', count(*) FROM quality_indicator
UNION ALL SELECT 'standard', count(*) FROM standard
UNION ALL SELECT 'measurement_result', count(*) FROM measurement_result
UNION ALL SELECT 'decision', count(*) FROM decision
UNION ALL SELECT 'notice', count(*) FROM notice;

-- 2. Контроли, наличие проб и измерений (включая незавершённый контроль 4).
SELECT c.control_id, c.control_date, e.full_name AS operator_name,
       count(DISTINCT s.sample_id) AS sample_count,
       count(m.result_id) AS measurement_count
FROM control c
JOIN employee e ON e.employee_id = c.operator_id
LEFT JOIN water_sample s ON s.control_id = c.control_id
LEFT JOIN measurement_result m ON m.sample_id = s.sample_id
GROUP BY c.control_id, c.control_date, e.full_name
ORDER BY c.control_id;

-- 3. Действующие нормативы на дату демонстрационного контроля.
SELECT i.indicator_name, i.unit, st.standard_id, st.min_value, st.max_value,
       st.valid_from, st.valid_to
FROM standard st
JOIN quality_indicator i ON i.indicator_id = st.indicator_id
WHERE DATE '2026-10-20' >= st.valid_from
  AND (st.valid_to IS NULL OR DATE '2026-10-20' <= st.valid_to)
ORDER BY i.indicator_id;

-- 4. Контрольный пересчёт статуса каждого измерения по связанному нормативу.
-- Алгоритм КТ2 выполняется в Java; этот SELECT используется для сверки.
SELECT s.control_id, s.sample_id, i.indicator_name, m.measured_value,
       st.min_value, st.max_value,
       CASE WHEN m.measured_value BETWEEN st.min_value AND st.max_value
            THEN 'норма' ELSE 'отклонение' END AS result_status
FROM measurement_result m
JOIN water_sample s ON s.sample_id = m.sample_id
JOIN standard st ON st.standard_id = m.standard_id
JOIN quality_indicator i ON i.indicator_id = st.indicator_id
ORDER BY s.control_id, s.sample_id, i.indicator_id;

-- 5. Количество отклонений по каждому контролю.
SELECT c.control_id,
       count(m.result_id) AS measurement_count,
       count(m.result_id) FILTER (WHERE m.measured_value NOT BETWEEN st.min_value AND st.max_value) AS deviation_count
FROM control c
LEFT JOIN water_sample s ON s.control_id = c.control_id
LEFT JOIN measurement_result m ON m.sample_id = s.sample_id
LEFT JOIN standard st ON st.standard_id = m.standard_id
GROUP BY c.control_id
ORDER BY c.control_id;

-- 6. Повторные отклонения в нескольких разных пробах.
SELECT s.control_id, i.indicator_name,
       count(*) AS deviation_count,
       count(DISTINCT s.sample_id) AS sample_count
FROM measurement_result m
JOIN water_sample s ON s.sample_id = m.sample_id
JOIN standard st ON st.standard_id = m.standard_id
JOIN quality_indicator i ON i.indicator_id = st.indicator_id
WHERE m.measured_value NOT BETWEEN st.min_value AND st.max_value
GROUP BY s.control_id, i.indicator_id, i.indicator_name
HAVING count(DISTINCT s.sample_id) > 1
ORDER BY s.control_id, i.indicator_id;

-- 7. Измерения, у которых дата не входит в период действия связанного норматива.
-- После seed.sql ожидается 0 строк; приложение должно проверять это при регистрации.
SELECT m.result_id, m.standard_id, m.measurement_date, st.valid_from, st.valid_to
FROM measurement_result m
JOIN standard st ON st.standard_id = m.standard_id
WHERE m.measurement_date < st.valid_from
   OR (st.valid_to IS NOT NULL AND m.measurement_date > st.valid_to);

-- 8. История решений и уведомлений, сформированных приложением.
-- До интеграции Java с PostgreSQL ожидается 0 строк.
SELECT d.decision_id, d.control_id, d.decision_status, d.decision_date,
       e.full_name AS responsible_name, d.comment, n.notice_id, n.message, n.created_at
FROM decision d
JOIN employee e ON e.employee_id = d.responsible_id
LEFT JOIN notice n ON n.decision_id = d.decision_id
ORDER BY d.control_id, d.decision_id;
