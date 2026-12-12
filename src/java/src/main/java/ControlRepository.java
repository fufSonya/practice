import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ControlRepository {
    private final Connection connection;

    ControlRepository(Connection connection) {
        this.connection = connection;
    }

    record ControlSummary(int id, LocalDate date, String location, int sampleCount) {}
    record HistoryEntry(int id, int controlId, LocalDate date, String status,
                        String responsible, String notice) {}
    private record SampleData(int id, LocalDate date, String location,
                              int labEmployeeId, List<Reading> readings) {}

    List<Employee> findEmployees() throws SQLException {
        List<Employee> employees = new ArrayList<>();
        String sql = "SELECT employee_id, full_name, position FROM employee ORDER BY employee_id";
        try (PreparedStatement st = connection.prepareStatement(sql);
             ResultSet rs = st.executeQuery()) {
            while (rs.next()) {
                employees.add(readEmployee(rs));
            }
        }
        return employees;
    }

    Employee findEmployee(int id) throws SQLException {
        String sql = "SELECT employee_id, full_name, position FROM employee WHERE employee_id = ?";
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, id);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? readEmployee(rs) : null;
            }
        }
    }

    private Employee readEmployee(ResultSet rs) throws SQLException {
        int id = rs.getInt("employee_id");
        String name = rs.getString("full_name");
        String position = rs.getString("position");
        if ("Ответственный специалист".equals(position)) {
            return new ResponsibleEmployee(id, name, position);
        }
        return new Employee(id, name, position);
    }

    List<Indicator> findIndicators() throws SQLException {
        List<Indicator> indicators = new ArrayList<>();
        String sql = "SELECT indicator_id, indicator_name, unit FROM quality_indicator ORDER BY indicator_id";
        try (PreparedStatement st = connection.prepareStatement(sql);
             ResultSet rs = st.executeQuery()) {
            while (rs.next()) {
                indicators.add(readIndicator(rs));
            }
        }
        return indicators;
    }

    private Indicator readIndicator(ResultSet rs) throws SQLException {
        return new Indicator(rs.getInt("indicator_id"), rs.getString("indicator_name"), rs.getString("unit"));
    }

    private Standard readStandard(ResultSet rs) throws SQLException {
        return new Standard(rs.getInt("standard_id"), readIndicator(rs),
                rs.getBigDecimal("min_value"), rs.getBigDecimal("max_value"),
                rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_to", LocalDate.class));
    }

    Standard findActiveStandard(int indicatorId, LocalDate date) throws SQLException {
        String sql = """
                SELECT st.standard_id, st.min_value, st.max_value, st.valid_from, st.valid_to,
                       i.indicator_id, i.indicator_name, i.unit
                FROM standard st
                JOIN quality_indicator i ON i.indicator_id = st.indicator_id
                WHERE st.indicator_id = ? AND st.valid_from <= ?
                  AND (st.valid_to IS NULL OR st.valid_to >= ?)
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, indicatorId);
            st.setObject(2, date);
            st.setObject(3, date);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Standard standard = readStandard(rs);
                if (rs.next()) {
                    throw new IllegalArgumentException("Найдено несколько действующих нормативов.");
                }
                return standard;
            }
        }
    }

    List<ControlSummary> findControls() throws SQLException {
        List<ControlSummary> controls = new ArrayList<>();
        String sql = """
                SELECT c.control_id, c.control_date, c.control_location, count(s.sample_id) AS sample_count
                FROM control c
                LEFT JOIN water_sample s ON s.control_id = c.control_id
                GROUP BY c.control_id, c.control_date, c.control_location
                ORDER BY c.control_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql);
             ResultSet rs = st.executeQuery()) {
            while (rs.next()) {
                controls.add(new ControlSummary(rs.getInt("control_id"),
                        rs.getObject("control_date", LocalDate.class),
                        rs.getString("control_location"), rs.getInt("sample_count")));
            }
        }
        return controls;
    }

    int insertControl(LocalDate date, String location, int operatorId) throws SQLException {
        String sql = """
                INSERT INTO control (control_date, control_location, operator_id)
                VALUES (?, ?, ?) RETURNING control_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setObject(1, date);
            st.setString(2, location);
            st.setInt(3, operatorId);
            return generatedId(st);
        }
    }

    int insertSample(int controlId, int labEmployeeId, LocalDate date, String location) throws SQLException {
        String sql = """
                INSERT INTO water_sample (control_id, lab_employee_id, sampling_date, sampling_location)
                VALUES (?, ?, ?, ?) RETURNING sample_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, controlId);
            st.setInt(2, labEmployeeId);
            st.setObject(3, date);
            st.setString(4, location);
            return generatedId(st);
        }
    }

    void insertReading(int sampleId, int standardId, BigDecimal value, LocalDate date) throws SQLException {
        String sql = """
                INSERT INTO measurement_result (sample_id, standard_id, measured_value, measurement_date)
                VALUES (?, ?, ?, ?)
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, sampleId);
            st.setInt(2, standardId);
            st.setBigDecimal(3, value);
            st.setObject(4, date);
            st.executeUpdate();
        }
    }

    Control findControl(int id, Employee responsible) throws SQLException {
        String sql = "SELECT control_date, control_location, operator_id FROM control WHERE control_id = ?";
        LocalDate date;
        String location;
        int operatorId;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, id);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                date = rs.getObject("control_date", LocalDate.class);
                location = rs.getString("control_location");
                operatorId = rs.getInt("operator_id");
            }
        }
        Control control = new Control(id, date, location, findEmployee(operatorId), responsible);
        control.registerResults(findSamples(id));
        return control;
    }

    private List<Sample> findSamples(int controlId) throws SQLException {
        Map<Integer, SampleData> samples = new LinkedHashMap<>();
        String sql = """
                SELECT s.sample_id, s.sampling_date, s.sampling_location, s.lab_employee_id,
                       m.result_id, m.standard_id, m.measured_value, m.measurement_date,
                       i.indicator_id, i.indicator_name, i.unit
                FROM water_sample s
                LEFT JOIN measurement_result m ON m.sample_id = s.sample_id
                LEFT JOIN standard st ON st.standard_id = m.standard_id
                LEFT JOIN quality_indicator i ON i.indicator_id = st.indicator_id
                WHERE s.control_id = ?
                ORDER BY s.sample_id, m.result_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, controlId);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("sample_id");
                    if (!samples.containsKey(id)) {
                        samples.put(id, new SampleData(id, rs.getObject("sampling_date", LocalDate.class),
                                rs.getString("sampling_location"), rs.getInt("lab_employee_id"), new ArrayList<>()));
                    }
                    // LEFT JOIN сохраняет и пробы, для которых ещё нет измерений.
                    if (rs.getObject("result_id") != null) {
                        Indicator indicator = readIndicator(rs);
                        Reading reading = new Reading(indicator, rs.getInt("standard_id"),
                                rs.getBigDecimal("measured_value"),
                                rs.getObject("measurement_date", LocalDate.class));
                        samples.get(id).readings().add(reading);
                    }
                }
            }
        }
        List<Sample> result = new ArrayList<>();
        for (SampleData sample : samples.values()) {
            result.add(new Sample(sample.id(), sample.date(), sample.location(), sample.labEmployeeId(), sample.readings()));
        }
        return result;
    }

    List<Standard> findStandardsForControl(int controlId) throws SQLException {
        List<Standard> standards = new ArrayList<>();
        String sql = """
                SELECT DISTINCT st.standard_id, st.min_value, st.max_value, st.valid_from, st.valid_to,
                       i.indicator_id, i.indicator_name, i.unit
                FROM water_sample s
                JOIN measurement_result m ON m.sample_id = s.sample_id
                JOIN standard st ON st.standard_id = m.standard_id
                JOIN quality_indicator i ON i.indicator_id = st.indicator_id
                WHERE s.control_id = ?
                ORDER BY st.standard_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, controlId);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    standards.add(readStandard(rs));
                }
            }
        }
        return standards;
    }

    int insertDecision(Decision decision) throws SQLException {
        String sql = """
                INSERT INTO decision (control_id, responsible_id, decision_status, decision_date)
                VALUES (?, ?, ?, ?) RETURNING decision_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, decision.controlId());
            st.setInt(2, decision.responsible().id());
            st.setString(3, decision.status());
            st.setObject(4, decision.date());
            return generatedId(st);
        }
    }

    void insertNotice(int decisionId, Notice notice) throws SQLException {
        String sql = "INSERT INTO notice (decision_id, message) VALUES (?, ?)";
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            st.setInt(1, decisionId);
            st.setString(2, notice.message());
            st.executeUpdate();
        }
    }

    List<HistoryEntry> findHistory() throws SQLException {
        List<HistoryEntry> history = new ArrayList<>();
        String sql = """
                SELECT d.decision_id, d.control_id, d.decision_date, d.decision_status,
                       e.full_name, n.message
                FROM decision d
                JOIN employee e ON e.employee_id = d.responsible_id
                LEFT JOIN notice n ON n.decision_id = d.decision_id
                ORDER BY d.decision_id
                """;
        try (PreparedStatement st = connection.prepareStatement(sql);
             ResultSet rs = st.executeQuery()) {
            while (rs.next()) {
                history.add(new HistoryEntry(rs.getInt("decision_id"), rs.getInt("control_id"),
                        rs.getObject("decision_date", LocalDate.class), rs.getString("decision_status"),
                        rs.getString("full_name"), rs.getString("message")));
            }
        }
        return history;
    }

    private int generatedId(PreparedStatement st) throws SQLException {
        try (ResultSet rs = st.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("Не удалось получить идентификатор новой записи.");
            }
            return rs.getInt(1);
        }
    }
}
