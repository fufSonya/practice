-- Запросы только для чтения, после интеграционных и ручных проверок.
SELECT current_database() AS database_name;
SELECT 'employee' AS table_name, count(*) AS row_count FROM employee
UNION ALL SELECT 'control', count(*) FROM control
UNION ALL SELECT 'water_sample', count(*) FROM water_sample
UNION ALL SELECT 'quality_indicator', count(*) FROM quality_indicator
UNION ALL SELECT 'standard', count(*) FROM standard
UNION ALL SELECT 'measurement_result', count(*) FROM measurement_result
UNION ALL SELECT 'decision', count(*) FROM decision
UNION ALL SELECT 'notice', count(*) FROM notice;

SELECT d.decision_id, d.control_id, d.decision_status,
       d.responsible_id, n.message AS notice_message
FROM decision d
LEFT JOIN notice n ON n.decision_id = d.decision_id
ORDER BY d.decision_id;
