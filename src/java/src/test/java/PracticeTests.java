import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Проверки предметной логики и интеграции с PostgreSQL.
 * Без аргументов выполняются только модульные проверки.
 * --integration дополнительно проверяет свежую отдельную БД water_quality_test.
 */
public final class PracticeTests {
    private static final LocalDate DATE = LocalDate.parse("2026-10-20");
    private static final LocalDate START = LocalDate.parse("2026-01-01");
    private static final Indicator PH = new Indicator(1, "pH", "ед. pH");
    private static final Indicator TURBIDITY = new Indicator(2, "Мутность", "условные ед.");
    private static final Standard PH_RULE = new Standard(1, PH, number("6"), number("9"), START, null);
    private static final Standard TURBIDITY_RULE = new Standard(2, TURBIDITY, number("0"), number("2"), START, null);
    private static final List<Standard> RULES = List.of(PH_RULE, TURBIDITY_RULE);
    private static final Employee OPERATOR = new Employee(103, "Оператор", "Оператор");
    private static final Employee RESPONSIBLE = new ResponsibleEmployee(101, "Ответственный", "Ответственный специалист");
    private static final String OK = "соответствует нормативам";
    private static final String CORRECTION = "требуются корректирующие действия";
    private static int passed;
    private static int failed;

    @FunctionalInterface
    private interface Check {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1 || (args.length == 1 && !args[0].equals("--integration"))) {
            throw new IllegalArgumentException("Допустимый аргумент: --integration");
        }

        System.out.println("Модульные проверки");
        unitTests();
        if (args.length == 1) {
            // Защита рабочей базы: интеграционные тесты не запускаются без явного выбора тестовой БД.
            try (Connection connection = Database.connect()) {
                require("water_quality_test".equals(scalar(connection, "SELECT current_database()")),
                        "Для тестов нужна отдельная БД water_quality_test.");
                require(counts(connection).equals(List.of(3, 4, 6, 2, 3, 12, 0, 0)),
                        "Тестовая БД должна содержать только исходные данные schema.sql и seed.sql.");
                System.out.println("Интеграционные проверки: PostgreSQL "
                        + connection.getMetaData().getDatabaseProductVersion());
                integrationTests(connection);
            }
        }
        System.out.printf("%nИтог: пройдено %d, не пройдено %d, всего %d.%n",
                passed, failed, passed + failed);
        if (failed != 0) {
            throw new IllegalStateException("Не все проверки пройдены.");
        }
    }

    private static BigDecimal number(String value) {
        return new BigDecimal(value);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void test(String id, String description, Check check) {
        try {
            check.run();
            passed++;
            System.out.printf("[PASS] %s — %s%n", id, description);
        } catch (Exception | AssertionError e) {
            failed++;
            System.out.printf("[FAIL] %s — %s: %s%n", id, description, e.getMessage());
        }
    }

    private static void rejected(Check action, String expectedMessage) throws Exception {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            require(e.getMessage().contains(expectedMessage), "Неожиданная ошибка: " + e.getMessage());
            return;
        }
        throw new AssertionError("Ожидался отказ: " + expectedMessage);
    }

    private static Reading reading(Indicator indicator, int ruleId, String value) {
        return new Reading(indicator, ruleId, number(value), DATE);
    }

    private static Sample sample(int id, Reading... readings) {
        return new Sample(id, DATE, "Точка " + id, 102, List.of(readings));
    }

    private static Sample sample(int id, String ph, String turbidity) {
        return sample(id, reading(PH, 1, ph), reading(TURBIDITY, 2, turbidity));
    }

    private static Control control(Employee responsible, Sample... samples) {
        Control control = new Control(1, DATE, "Выход сооружений", OPERATOR, responsible);
        control.registerResults(List.of(samples));
        return control;
    }

    private static void checkOutcome(Control control, int deviations, Map<String, Integer> repeated,
                                     String status) {
        require(control.checkData(RULES).isEmpty(), "Данные должны пройти проверку");
        var results = control.compareWithStandards(RULES);
        long actualDeviations = results.values().stream().flatMap(List::stream)
                .filter(result -> !result.withinNorm()).count();
        require(actualDeviations == deviations, "Отклонений: " + actualDeviations);
        var actualRepeated = new QualityAnalyzer().findRepeatedDeviations(control.samples(), RULES);
        require(actualRepeated.equals(repeated), "Повторные отклонения: " + actualRepeated);
        Notice notice = control.createNonconformityNotice(results, actualRepeated);
        require(deviations == 0 ? notice == null : notice != null && notice.deviations().size() == deviations,
                "Неверное уведомление");
        require(control.makeDecision(results, notice).status().equals(status), "Неверное решение");
    }

    private static void unitTests() {
        test("U-01", "4 измерения, 2 отклонения, Мутность=2, требуется коррекция", () ->
                checkOutcome(control(RESPONSIBLE, sample(1, "7.2", "2.2"), sample(2, "8.1", "2.5")),
                        2, Map.of("Мутность", 2), CORRECTION));
        test("U-02", "pH 6 и 9, мутность 0 и 2: все в норме", () ->
                checkOutcome(control(RESPONSIBLE, sample(1, "6", "0"), sample(2, "9", "2")),
                        0, Map.of(), OK));
        test("U-03", "Одно отклонение: уведомление есть, повторов нет", () ->
                checkOutcome(control(RESPONSIBLE, sample(1, "7", "2.4"), sample(2, "7.5", "1.2")),
                        1, Map.of(), CORRECTION));
        test("U-04", "pH 5.999 и 9.001: отклонения снизу и сверху", () ->
                checkOutcome(control(RESPONSIBLE, sample(1, "5.999", "1"), sample(2, "9.001", "1")),
                        2, Map.of("pH", 2), CORRECTION));
        test("U-05", "Точный норматив 7.00: 7.0 допустимо, 7.0001 нет", () -> {
            Standard exact = new Standard(4, PH, number("7.0"), number("7.00"), START, null);
            require(exact.accepts(number("7.0")) && !exact.accepts(number("7.0001")),
                    "Неверная проверка точного значения");
        });
        test("U-06", "Пустой контроль и проба без измерений отклоняются", () -> {
            require(!control(RESPONSIBLE).checkData(RULES).isEmpty(), "Пустой контроль принят");
            require(!control(RESPONSIBLE, sample(1)).checkData(RULES).isEmpty(), "Пустая проба принята");
        });
        test("U-07", "Нет норматива: ошибка проверки, алгоритм 2 пропускает измерения", () -> {
            Control c = control(RESPONSIBLE, sample(1, reading(PH, 99, "5")),
                    sample(2, reading(PH, 99, "5")));
            require(!c.checkData(RULES).isEmpty(), "Отсутствующий норматив принят");
            require(new QualityAnalyzer().findRepeatedDeviations(c.samples(), RULES).isEmpty(),
                    "Несопоставленное измерение посчитано отклонением");
        });
        test("U-08", "Дублирование показателя в одной пробе отклоняется", () -> {
            Control c = control(RESPONSIBLE, sample(1, reading(PH, 1, "7"), reading(PH, 1, "8")));
            require(!c.checkData(RULES).isEmpty(), "Дубликат принят");
        });
        test("U-09", "min > max, дубликат норматива и истёкший период отклоняются", () -> {
            Control c = control(RESPONSIBLE, sample(1, "7", "1"));
            Standard invalid = new Standard(1, PH, number("9"), number("6"), START, null);
            require(!c.checkData(List.of(invalid, TURBIDITY_RULE)).isEmpty(), "Неверные границы приняты");
            require(!c.checkData(List.of(PH_RULE, PH_RULE, TURBIDITY_RULE)).isEmpty(), "Дубликат принят");
            Standard expired = new Standard(1, PH, number("6"), number("9"),
                    LocalDate.parse("2025-01-01"), LocalDate.parse("2025-12-31"));
            require(!c.checkData(List.of(expired, TURBIDITY_RULE)).isEmpty(), "Истёкший норматив принят");
        });
        test("U-10", "Алгоритм 2 прекращает поиск после первого совпадения", () -> {
            Standard secondMatch = new Standard(1, PH, number("8"), number("9"), START, null);
            Control c = control(RESPONSIBLE, sample(1, "7", "1"), sample(2, "7", "1"));
            require(new QualityAnalyzer().findRepeatedDeviations(c.samples(),
                    List.of(PH_RULE, secondMatch, TURBIDITY_RULE)).isEmpty(), "Учтён второй норматив");
        });
        test("U-11", "Оператор не может фиксировать решение", () -> {
            Control c = control(OPERATOR, sample(1, "7", "1"));
            rejected(() -> c.makeDecision(c.compareWithStandards(RULES), null), "не уполномочен");
        });
    }

    private static String scalar(Connection c, String sql) throws SQLException {
        try (Statement statement = c.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            require(rs.next(), "Запрос не вернул строку");
            return rs.getString(1);
        }
    }

    private static int count(Connection c, String table) throws SQLException {
        return Integer.parseInt(scalar(c, "SELECT count(*) FROM " + table));
    }

    private static List<Integer> counts(Connection c) throws SQLException {
        return List.of(count(c, "employee"), count(c, "control"), count(c, "water_sample"),
                count(c, "quality_indicator"), count(c, "standard"), count(c, "measurement_result"),
                count(c, "decision"), count(c, "notice"));
    }

    private static void execute(Connection c, String sql) throws SQLException {
        try (Statement statement = c.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static void sqlRejected(Check action, String sqlState) throws Exception {
        try {
            action.run();
        } catch (SQLException e) {
            require(sqlState.equals(e.getSQLState()), "Ожидался SQLSTATE " + sqlState
                    + ", получен " + e.getSQLState() + ": " + e.getMessage());
            return;
        }
        throw new AssertionError("Ожидалась ошибка SQLSTATE " + sqlState);
    }

    private static void checkStoredOutcome(Connection c, ControlService service, int controlId,
                                           int deviations, Map<String, Integer> repeated, String status)
            throws SQLException {
        int oldDecisions = count(c, "decision");
        int oldNotices = count(c, "notice");
        var outcome = service.runControl(controlId, 101);
        long actualDeviations = outcome.results().values().stream().flatMap(List::stream)
                .filter(result -> !result.withinNorm()).count();
        require(actualDeviations == deviations, "Отклонений: " + actualDeviations);
        require(outcome.repeated().equals(repeated), "Повторы: " + outcome.repeated());
        require(outcome.decision().status().equals(status), "Неверное решение");
        require(deviations == 0 ? outcome.decision().notice() == null
                : outcome.decision().notice() != null && outcome.decision().notice().deviations().size() == deviations,
                "Неверное уведомление");
        require(count(c, "decision") == oldDecisions + 1, "Решение не записано");
        require(count(c, "notice") == oldNotices + (deviations > 0 ? 1 : 0), "Неверное число уведомлений");
        var history = service.history().stream().filter(row -> row.id() == outcome.decisionId()).findFirst();
        require(history.isPresent() && history.get().controlId() == controlId
                && status.equals(history.get().status())
                && (history.get().notice() != null) == (deviations > 0), "Неверная история решения");
    }

    private static ControlService.ReadingInput input(int indicator, String value, LocalDate date) {
        return new ControlService.ReadingInput(indicator, number(value), date);
    }

    private static ControlService.ControlInput registration(String location,
                                                                ControlService.ReadingInput... readings) {
        return new ControlService.ControlInput(103, DATE, "Тестовый контроль",
                List.of(new ControlService.SampleInput(102, DATE, location, List.of(readings))));
    }

    private static void integrationTests(Connection c) {
        ControlService service = new ControlService(c);
        test("I-01", "Из БД прочитаны 4 контроля, 3 сотрудника, 2 показателя; история пуста", () -> {
            require(service.controls().stream().map(ControlRepository.ControlSummary::sampleCount).toList()
                    .equals(List.of(2, 2, 2, 0)), "Неверный список контролей");
            require(service.employees().size() == 3 && service.indicators().size() == 2,
                    "Неверные справочники");
            require(service.history().isEmpty(), "История не пуста");
        });
        test("I-02", "Контроль 1: 2 отклонения, Мутность=2, решение и уведомление записаны", () ->
                checkStoredOutcome(c, service, 1, 2, Map.of("Мутность", 2), CORRECTION));
        test("I-03", "Контроль 2: все границы допустимы, решение записано без уведомления", () ->
                checkStoredOutcome(c, service, 2, 0, Map.of(), OK));
        test("I-04", "Контроль 3: одно отклонение, повторов нет, уведомление записано", () ->
                checkStoredOutcome(c, service, 3, 1, Map.of(), CORRECTION));
        test("I-05", "Контроль 4 без проб: отказ, таблицы не изменены", () -> {
            var before = counts(c);
            rejected(() -> service.runControl(4, 101), "хотя бы одна проба");
            require(counts(c).equals(before), "БД изменилась");
        });
        test("I-06", "Несуществующий контроль 999999 и сотрудник 999999: отказ без записи", () -> {
            var before = counts(c);
            rejected(() -> service.runControl(999999, 101), "не найден");
            rejected(() -> service.runControl(1, 999999), "не найден");
            require(counts(c).equals(before), "БД изменилась");
        });
        test("I-07", "Сотрудник 102 не имеет полномочий: отказ без записи", () -> {
            var before = counts(c);
            rejected(() -> service.runControl(1, 102), "не уполномочен");
            require(counts(c).equals(before), "БД изменилась");
        });
        test("I-08", "Регистрация pH 7.2, мутность 1.5: +1 контроль, +1 проба, +2 измерения", () -> {
            var before = counts(c);
            int id = service.registerControl(registration("Точка 1", input(1, "7.2", DATE),
                    input(2, "1.5", DATE)));
            var after = counts(c);
            require(after.equals(List.of(before.get(0), before.get(1) + 1, before.get(2) + 1,
                    before.get(3), before.get(4), before.get(5) + 2, before.get(6), before.get(7))),
                    "Неверное количество записей: " + after);
            require(service.controls().stream().anyMatch(row -> row.id() == id && row.sampleCount() == 1),
                    "Новый контроль отсутствует");
            checkStoredOutcome(c, service, id, 0, Map.of(), OK);
        });
        test("I-09", "Дублирование показателя после первой вставки: полный откат регистрации", () -> {
            var before = counts(c);
            rejected(() -> service.registerControl(registration("Точка 1", input(1, "7.2", DATE),
                    input(1, "7.3", DATE))), "повторяется");
            require(counts(c).equals(before), "Часть записей сохранилась");
        });
        test("I-10", "Нет норматива и дата измерения раньше отбора: полный откат", () -> {
            var before = counts(c);
            rejected(() -> service.registerControl(registration("Точка 1", input(1, "7", DATE),
                    input(999999, "1", DATE))), "отсутствует действующий норматив");
            rejected(() -> service.registerControl(registration("Точка 1", input(1, "7", DATE),
                    input(2, "1", DATE.minusDays(1)))), "Некорректное значение или дата");
            require(counts(c).equals(before), "Часть записей сохранилась");
        });
        test("I-11", "Место пробы из 201 символа: SQLSTATE 22001, откат контроля", () -> {
            var before = counts(c);
            sqlRejected(() -> service.registerControl(registration("а".repeat(201), input(1, "7", DATE))), "22001");
            require(counts(c).equals(before), "Часть записей сохранилась");
        });
        test("I-12", "Искусственный запрет вставки уведомления: откат решения и уведомления", () -> {
            var before = counts(c);
            execute(c, "ALTER TABLE notice ADD CONSTRAINT test_reject_notice CHECK (false) NOT VALID");
            try {
                sqlRejected(() -> service.runControl(1, 101), "23514");
                require(counts(c).equals(before), "Решение сохранилось отдельно от уведомления");
            } finally {
                execute(c, "ALTER TABLE notice DROP CONSTRAINT test_reject_notice");
            }
        });
        test("I-13", "PK, FK, UNIQUE, CHECK и EXCLUDE отклоняют некорректные SQL-операции", () -> {
            var before = counts(c);
            sqlRejected(() -> execute(c, "INSERT INTO employee(employee_id, full_name, position) VALUES (101, 'Тест', 'Тест')"), "23505");
            sqlRejected(() -> execute(c, "INSERT INTO control(control_date, control_location, operator_id) VALUES (CURRENT_DATE, 'Тест', 999999)"), "23503");
            sqlRejected(() -> execute(c, "INSERT INTO measurement_result(sample_id, standard_id, measured_value, measurement_date) VALUES (1, 1, 7, DATE '2026-10-20')"), "23505");
            sqlRejected(() -> execute(c, "INSERT INTO standard(indicator_id, min_value, max_value, valid_from) VALUES (1, 9, 6, DATE '2024-01-01')"), "23514");
            sqlRejected(() -> execute(c, "INSERT INTO standard(indicator_id, min_value, max_value, valid_from) VALUES (1, 6, 9, DATE '2026-10-20')"), "23P01");
            sqlRejected(() -> execute(c, "DELETE FROM employee WHERE employee_id=103"), "23503");
            require(counts(c).equals(before), "БД изменилась");
        });
        test("I-14", "Новое JDBC-соединение: история содержит 4 решения и 2 уведомления", () -> {
            try (Connection another = Database.connect()) {
                require("water_quality_test".equals(scalar(another, "SELECT current_database()")), "Другая БД");
                var history = new ControlService(another).history();
                require(history.size() == 4 && history.stream().filter(row -> row.notice() != null).count() == 2,
                        "Решений: " + history.size() + ", уведомлений: "
                                + history.stream().filter(row -> row.notice() != null).count());
                require(counts(another).equals(List.of(3, 5, 7, 2, 3, 14, 4, 2)), "Неверное итоговое состояние");
            }
        });
    }
}
