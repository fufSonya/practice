import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ControlService {
    private final Connection connection;
    private final ControlRepository repository;

    record ReadingInput(int indicatorId, BigDecimal value, LocalDate date) {}
    record SampleInput(int labEmployeeId, LocalDate date, String location, List<ReadingInput> readings) {}
    record ControlInput(int operatorId, LocalDate date, String location, List<SampleInput> samples) {}
    record ControlOutcome(int decisionId, Decision decision,
                          Map<Sample, List<MeasurementResult>> results,
                          Map<String, Integer> repeated) {}

    ControlService(Connection connection) {
        this.connection = connection;
        this.repository = new ControlRepository(connection);
    }

    List<Employee> employees() throws SQLException {
        return repository.findEmployees();
    }

    List<Indicator> indicators() throws SQLException {
        return repository.findIndicators();
    }

    List<ControlRepository.ControlSummary> controls() throws SQLException {
        return repository.findControls();
    }

    List<ControlRepository.HistoryEntry> history() throws SQLException {
        return repository.findHistory();
    }

    // Регистрация контроля, проб и измерений выполняется одной транзакцией.
    int registerControl(ControlInput input) throws SQLException {
        if (input.date() == null || input.location() == null || input.location().isBlank()
                || input.samples().isEmpty()) {
            throw new IllegalArgumentException("Заполните сведения о контроле и добавьте хотя бы одну пробу.");
        }
        return transaction(() -> {
            requireEmployee(input.operatorId());
            int controlId = repository.insertControl(input.date(), input.location(), input.operatorId());
            for (SampleInput sample : input.samples()) {
                requireEmployee(sample.labEmployeeId());
                if (sample.date() == null || sample.location() == null || sample.location().isBlank()
                        || sample.readings().isEmpty()) {
                    throw new IllegalArgumentException("У пробы должны быть дата, место и измерения.");
                }
                int sampleId = repository.insertSample(controlId, sample.labEmployeeId(),
                        sample.date(), sample.location());
                Set<Integer> indicators = new HashSet<>();
                for (ReadingInput reading : sample.readings()) {
                    if (!indicators.add(reading.indicatorId())) {
                        throw new IllegalArgumentException("Показатель повторяется в одной пробе.");
                    }
                    if (reading.value() == null || reading.date() == null
                            || reading.date().isBefore(sample.date())) {
                        throw new IllegalArgumentException("Некорректное значение или дата измерения.");
                    }
                    Standard standard = repository.findActiveStandard(reading.indicatorId(), reading.date());
                    if (standard == null) {
                        throw new IllegalArgumentException("Для показателя " + reading.indicatorId()
                                + " отсутствует действующий норматив.");
                    }
                    repository.insertReading(sampleId, standard.id(), reading.value(), reading.date());
                }
            }
            return controlId;
        });
    }

    // Те же операции КТ3, но пробы и нормативы загружаются из PostgreSQL.
    ControlOutcome runControl(int controlId, int responsibleId) throws SQLException {
        return transaction(() -> {
            Employee responsible = requireEmployee(responsibleId);
            Control control = repository.findControl(controlId, responsible);
            if (control == null) {
                throw new IllegalArgumentException("Контроль " + controlId + " не найден.");
            }
            if (!responsible.canApprove()) {
                throw new IllegalArgumentException("Сотрудник не уполномочен фиксировать решение.");
            }
            List<Standard> standards = repository.findStandardsForControl(controlId);
            List<String> errors = control.checkData(standards);
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(String.join(System.lineSeparator(), errors));
            }

            Map<Sample, List<MeasurementResult>> results = control.compareWithStandards(standards);
            Map<String, Integer> repeated = new QualityAnalyzer()
                    .findRepeatedDeviations(control.samples(), standards);
            Notice notice = control.createNonconformityNotice(results, repeated);
            Decision decision = control.makeDecision(results, notice);

            // Решение и уведомление либо сохраняются вместе, либо откатываются оба.
            int decisionId = repository.insertDecision(decision);
            if (notice != null) {
                repository.insertNotice(decisionId, notice);
            }
            return new ControlOutcome(decisionId, decision, results, repeated);
        });
    }

    private Employee requireEmployee(int id) throws SQLException {
        Employee employee = repository.findEmployee(id);
        if (employee == null) {
            throw new IllegalArgumentException("Сотрудник " + id + " не найден.");
        }
        return employee;
    }

    private interface SqlWork<T> {
        T execute() throws SQLException;
    }

    private <T> T transaction(SqlWork<T> work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            T result = work.execute();
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                e.addSuppressed(rollbackError);
                try {
                    connection.close();
                } catch (SQLException closeError) {
                    e.addSuppressed(closeError);
                }
            }
            throw e;
        } finally {
            if (!connection.isClosed()) {
                connection.setAutoCommit(true);
            }
        }
    }
}
