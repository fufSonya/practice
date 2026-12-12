import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Scanner;

public final class Main {
    public static void main(String[] args) {
        try (Connection connection = Database.connect();
             Scanner scanner = new Scanner(System.in)) {
            System.out.println("Подключение к PostgreSQL " + connection.getMetaData().getDatabaseProductVersion()
                    + " выполнено.");
            ControlService service = new ControlService(connection);
            runMenu(scanner, service);
        } catch (SQLException | IllegalArgumentException e) {
            System.err.println("Не удалось запустить программу: " + e.getMessage());
        }
    }

    private static void runMenu(Scanner scanner, ControlService service) {
        while (true) {
            System.out.println();
            System.out.println("Контроль качества питьевой воды");
            System.out.println("1. Список контролей");
            System.out.println("2. Зарегистрировать контроль и результаты измерений");
            System.out.println("3. Выполнить проверку качества воды");
            System.out.println("4. История решений");
            System.out.println("0. Выход");
            try {
                switch (read(scanner, "Выберите действие")) {
                    case "1" -> showControls(service);
                    case "2" -> register(scanner, service);
                    case "3" -> check(scanner, service);
                    case "4" -> showHistory(service);
                    case "0" -> { return; }
                    default -> System.out.println("Неизвестный пункт меню.");
                }
            } catch (DateTimeParseException e) {
                System.out.println("Ошибка: используйте формат даты ГГГГ-ММ-ДД.");
            } catch (IllegalArgumentException | SQLException e) {
                System.out.println("Ошибка: " + e.getMessage());
            } catch (NoSuchElementException e) {
                return;
            }
        }
    }

    private static void showControls(ControlService service) throws SQLException {
        List<ControlRepository.ControlSummary> controls = service.controls();
        if (controls.isEmpty()) {
            System.out.println("Контроли не зарегистрированы.");
        }
        for (var control : controls) {
            System.out.printf("№ %d | %s | %s | Проб: %d%n",
                    control.id(), control.date(), control.location(), control.sampleCount());
        }
    }

    private static void showEmployees(ControlService service) throws SQLException {
        System.out.println("Сотрудники:");
        for (Employee employee : service.employees()) {
            System.out.printf("%d — %s (%s)%n", employee.id(), employee.fullName(), employee.position());
        }
    }

    private static void register(Scanner scanner, ControlService service) throws SQLException {
        showEmployees(service);
        int operatorId = positiveInt(scanner, "Идентификатор оператора");
        LocalDate controlDate = date(scanner, "Дата контроля");
        String controlLocation = read(scanner, "Место контроля");
        int sampleCount = positiveInt(scanner, "Количество проб");

        System.out.println("Показатели:");
        for (Indicator indicator : service.indicators()) {
            System.out.printf("%d — %s (%s)%n", indicator.id(), indicator.name(), indicator.unit());
        }

        List<ControlService.SampleInput> samples = new ArrayList<>();
        for (int i = 1; i <= sampleCount; i++) {
            System.out.println("Проба " + i);
            int labEmployeeId = positiveInt(scanner, "Идентификатор лабораторного сотрудника");
            LocalDate sampleDate = date(scanner, "Дата отбора пробы");
            String sampleLocation = read(scanner, "Место отбора пробы");
            int readingCount = positiveInt(scanner, "Количество измерений");
            List<ControlService.ReadingInput> readings = new ArrayList<>();
            for (int j = 1; j <= readingCount; j++) {
                System.out.println("Измерение " + j);
                int indicatorId = positiveInt(scanner, "Идентификатор показателя");
                BigDecimal value;
                try {
                    value = new BigDecimal(read(scanner, "Фактическое значение").replace(',', '.'));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Значение измерения должно быть конечным числом.");
                }
                LocalDate readingDate = date(scanner, "Дата измерения");
                readings.add(new ControlService.ReadingInput(indicatorId, value, readingDate));
            }
            samples.add(new ControlService.SampleInput(labEmployeeId, sampleDate, sampleLocation, readings));
        }

        int id = service.registerControl(new ControlService.ControlInput(
                operatorId, controlDate, controlLocation, samples));
        System.out.println("Контроль № " + id + " зарегистрирован. Пробы и измерения сохранены в БД.");
    }

    private static void check(Scanner scanner, ControlService service) throws SQLException {
        int controlId = positiveInt(scanner, "Идентификатор контроля");
        showEmployees(service);
        int responsibleId = positiveInt(scanner, "Идентификатор ответственного сотрудника");
        ControlService.ControlOutcome outcome = service.runControl(controlId, responsibleId);

        System.out.println("1. Проверка входных данных");
        System.out.println("Данные корректны.");
        System.out.println();
        System.out.println("2. Проверка качества воды");
        outcome.results().forEach((sample, results) -> {
            System.out.println("Проба " + sample.id() + ":");
            for (MeasurementResult result : results) {
                System.out.println("  " + result.indicator().name() + ": "
                        + result.value().toPlainString() + " — " + result.status());
            }
        });

        System.out.println();
        System.out.println("3. Поиск повторных отклонений");
        if (outcome.repeated().isEmpty()) {
            System.out.println("Повторных отклонений нет.");
        } else {
            outcome.repeated().forEach((name, count) ->
                    System.out.println(name + ": " + count + " отклонения"));
        }

        System.out.println();
        System.out.println("4. Формирование уведомления");
        Notice notice = outcome.decision().notice();
        if (notice == null) {
            System.out.println("Уведомление не требуется.");
        } else {
            System.out.println(notice.message());
            System.out.println("Количество отклонений: " + notice.deviations().size());
        }

        System.out.println();
        System.out.println("5. Сохранение истории контроля");
        System.out.println("Решение: " + outcome.decision().status());
        System.out.println("Решение № " + outcome.decisionId() + " сохранено в БД.");
    }

    private static void showHistory(ControlService service) throws SQLException {
        List<ControlRepository.HistoryEntry> history = service.history();
        if (history.isEmpty()) {
            System.out.println("История решений пуста.");
        }
        for (var entry : history) {
            System.out.printf("Решение № %d | Контроль № %d | %s | %s%n",
                    entry.id(), entry.controlId(), entry.date(), entry.status());
            System.out.println("  Ответственный: " + entry.responsible());
            if (entry.notice() != null) {
                System.out.println("  Уведомление: " + entry.notice());
            }
        }
        System.out.println("Записей в истории: " + history.size());
    }

    private static String read(Scanner scanner, String prompt) {
        System.out.print(prompt + ": ");
        return scanner.nextLine().trim();
    }

    private static int positiveInt(Scanner scanner, String prompt) {
        int value;
        try {
            value = Integer.parseInt(read(scanner, prompt));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Введите целое положительное число.");
        }
        if (value <= 0) {
            throw new IllegalArgumentException("Введите целое положительное число.");
        }
        return value;
    }

    private static LocalDate date(Scanner scanner, String prompt) {
        return LocalDate.parse(read(scanner, prompt + " (ГГГГ-ММ-ДД)"));
    }
}
