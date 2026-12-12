import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

class Employee {
    private final int id;
    private final String fullName;
    private final String position;

    Employee(int id, String fullName, String position) {
        this.id = id;
        this.fullName = fullName;
        this.position = position;
    }

    int id() { return id; }
    String fullName() { return fullName; }
    String position() { return position; }

    boolean canApprove() {
        return false;
    }
}

final class ResponsibleEmployee extends Employee {
    ResponsibleEmployee(int id, String fullName, String position) {
        super(id, fullName, position);
    }

    @Override
    boolean canApprove() {
        return true;
    }
}

final class Indicator {
    private final int id;
    private final String name;
    private final String unit;

    Indicator(int id, String name, String unit) {
        this.id = id;
        this.name = name;
        this.unit = unit;
    }

    int id() { return id; }
    String name() { return name; }
    String unit() { return unit; }
}

interface RangeRule {
    boolean accepts(BigDecimal value, BigDecimal minimum, BigDecimal maximum);
}

final class InclusiveRangeRule implements RangeRule {
    @Override
    public boolean accepts(BigDecimal value, BigDecimal minimum, BigDecimal maximum) {
        return minimum.compareTo(value) <= 0 && value.compareTo(maximum) <= 0;
    }
}

final class ExactValueRule implements RangeRule {
    @Override
    public boolean accepts(BigDecimal value, BigDecimal minimum, BigDecimal maximum) {
        return value.compareTo(minimum) == 0 && value.compareTo(maximum) == 0;
    }
}

final class Standard {
    private final int id;
    private final Indicator indicator;
    private final BigDecimal minimum;
    private final BigDecimal maximum;
    private final LocalDate validFrom;
    private final LocalDate validTo;
    private final RangeRule rule;

    Standard(int id, Indicator indicator, BigDecimal minimum, BigDecimal maximum,
             LocalDate validFrom, LocalDate validTo) {
        this.id = id;
        this.indicator = indicator;
        this.minimum = minimum;
        this.maximum = maximum;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.rule = minimum != null && maximum != null && minimum.compareTo(maximum) == 0
                ? new ExactValueRule() : new InclusiveRangeRule();
    }

    int id() { return id; }
    Indicator indicator() { return indicator; }
    BigDecimal minimum() { return minimum; }
    BigDecimal maximum() { return maximum; }
    LocalDate validFrom() { return validFrom; }
    LocalDate validTo() { return validTo; }

    boolean appliesOn(LocalDate date) {
        return date != null && validFrom != null && !date.isBefore(validFrom)
                && (validTo == null || !date.isAfter(validTo));
    }

    boolean accepts(BigDecimal value) {
        return rule.accepts(value, minimum, maximum);
    }
}

final class Reading {
    private final Indicator indicator;
    private final int standardId;
    private final BigDecimal value;
    private final LocalDate date;

    Reading(Indicator indicator, int standardId, BigDecimal value, LocalDate date) {
        this.indicator = indicator;
        this.standardId = standardId;
        this.value = value;
        this.date = date;
    }

    Indicator indicator() { return indicator; }
    int standardId() { return standardId; }
    BigDecimal value() { return value; }
    LocalDate date() { return date; }
}

final class MeasurementResult {
    private final Sample sample;
    private final Standard standard;
    private final BigDecimal value;
    private final boolean withinNorm;

    MeasurementResult(Sample sample, Standard standard, BigDecimal value) {
        this.sample = sample;
        this.standard = standard;
        this.value = value;
        this.withinNorm = standard.accepts(value);
    }

    Sample sample() { return sample; }
    Standard standard() { return standard; }
    Indicator indicator() { return standard.indicator(); }
    BigDecimal value() { return value; }
    boolean withinNorm() { return withinNorm; }
    String status() { return withinNorm ? "норма" : "отклонение"; }
}

final class Sample {
    private final int id;
    private final LocalDate date;
    private final String location;
    private final int labEmployeeId;
    private final List<Reading> readings;

    Sample(int id, LocalDate date, String location, int labEmployeeId, List<Reading> readings) {
        this.id = id;
        this.date = date;
        this.location = location;
        this.labEmployeeId = labEmployeeId;
        this.readings = List.copyOf(readings);
    }

    int id() { return id; }
    LocalDate date() { return date; }
    String location() { return location; }
    int labEmployeeId() { return labEmployeeId; }
    List<Reading> readings() { return readings; }

    List<MeasurementResult> checkWaterQuality(Map<Integer, Standard> standardsById) {
        List<MeasurementResult> results = new ArrayList<>();
        for (Reading reading : readings) {
            Standard standard = standardsById.get(reading.standardId());
            results.add(new MeasurementResult(this, standard, reading.value()));
        }
        return List.copyOf(results);
    }
}

final class QualityAnalyzer {
    // Алгоритм 2: найти первый подходящий норматив, затем оставить только повторы.
    Map<String, Integer> findRepeatedDeviations(List<Sample> samples, List<Standard> standards) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Sample sample : samples) {
            for (Reading reading : sample.readings()) {
                for (Standard standard : standards) {
                    if (standard.id() == reading.standardId()) {
                        if (!standard.accepts(reading.value())) {
                            counts.merge(reading.indicator().name(), 1, Integer::sum);
                        }
                        break;
                    }
                }
            }
        }
        counts.values().removeIf(count -> count <= 1);
        return counts;
    }
}

final class Notice {
    private final Employee recipient;
    private final List<MeasurementResult> deviations;
    private final Map<String, Integer> repeatedDeviations;

    Notice(Employee recipient, List<MeasurementResult> deviations, Map<String, Integer> repeatedDeviations) {
        this.recipient = recipient;
        this.deviations = List.copyOf(deviations);
        this.repeatedDeviations = Map.copyOf(repeatedDeviations);
    }

    Employee recipient() { return recipient; }
    List<MeasurementResult> deviations() { return deviations; }
    Map<String, Integer> repeatedDeviations() { return repeatedDeviations; }

    String message() {
        return "Обнаружены отклонения от нормативов качества воды.";
    }
}

final class Decision {
    private final int controlId;
    private final LocalDate date;
    private final Employee responsible;
    private final Map<Sample, List<MeasurementResult>> results;
    private final Notice notice;
    private final String status;

    Decision(int controlId, LocalDate date, Employee responsible,
             Map<Sample, List<MeasurementResult>> results, Notice notice) {
        this.controlId = controlId;
        this.date = date;
        this.responsible = responsible;
        this.results = Map.copyOf(results);
        this.notice = notice;
        boolean hasDeviations = results.values().stream().flatMap(List::stream)
                .anyMatch(result -> !result.withinNorm());
        this.status = hasDeviations ? "требуются корректирующие действия" : "соответствует нормативам";
    }

    int controlId() { return controlId; }
    LocalDate date() { return date; }
    Employee responsible() { return responsible; }
    Notice notice() { return notice; }
    String status() { return status; }
}

final class Control {
    private final int id;
    private final LocalDate date;
    private final String location;
    private final Employee operator;
    private final Employee responsible;
    private List<Sample> samples = List.of();

    Control(int id, LocalDate date, String location, Employee operator, Employee responsible) {
        this.id = id;
        this.date = date;
        this.location = location;
        this.operator = operator;
        this.responsible = responsible;
    }

    int id() { return id; }
    LocalDate date() { return date; }
    String location() { return location; }
    Employee operator() { return operator; }
    List<Sample> samples() { return samples; }

    void registerResults(List<Sample> samples) {
        this.samples = List.copyOf(samples);
    }

    List<String> checkData(List<Standard> standards) {
        List<String> errors = new ArrayList<>();
        if (id <= 0 || date == null || location == null || location.isBlank()) {
            errors.add("Не заполнены сведения о контроле.");
        }
        if (operator == null || operator.id() <= 0 || responsible == null || responsible.id() <= 0) {
            errors.add("Не указан сотрудник.");
        }
        if (samples.isEmpty()) {
            errors.add("У контроля должна быть хотя бы одна проба.");
            return errors;
        }

        Map<Integer, Standard> byId = new LinkedHashMap<>();
        for (Standard standard : standards) {
            Indicator indicator = standard.indicator();
            if (indicator == null || indicator.name() == null || indicator.name().isBlank()) {
                errors.add("В нормативе не указан показатель.");
                continue;
            }
            if (byId.putIfAbsent(standard.id(), standard) != null) {
                errors.add("Норматив указан повторно: " + standard.id());
            }
            if (standard.minimum() == null || standard.maximum() == null
                    || standard.minimum().compareTo(standard.maximum()) > 0) {
                errors.add("Некорректные границы норматива для «" + indicator.name() + "».");
            }
            if (standard.validFrom() == null || (standard.validTo() != null
                    && standard.validTo().isBefore(standard.validFrom()))) {
                errors.add("Некорректный период действия норматива.");
            }
        }

        Set<Integer> sampleIds = new HashSet<>();
        for (Sample sample : samples) {
            if (sample.id() <= 0 || !sampleIds.add(sample.id()) || sample.date() == null
                    || sample.location() == null || sample.location().isBlank()
                    || sample.labEmployeeId() <= 0) {
                errors.add("Некорректные сведения о пробе " + sample.id() + ".");
            }
            if (sample.readings().isEmpty()) {
                errors.add("У пробы " + sample.id() + " нет измерений.");
                continue;
            }
            Set<Integer> indicators = new HashSet<>();
            for (Reading reading : sample.readings()) {
                Indicator indicator = reading.indicator();
                if (indicator == null || indicator.name() == null || indicator.name().isBlank()) {
                    errors.add("В измерении не указан показатель.");
                    continue;
                }
                if (!indicators.add(indicator.id())) {
                    errors.add("Показатель «" + indicator.name() + "» повторяется в одной пробе.");
                }
                if (reading.value() == null) {
                    errors.add("Не указано значение показателя «" + indicator.name() + "».");
                }
                Standard standard = byId.get(reading.standardId());
                if (standard == null || standard.indicator().id() != indicator.id()) {
                    errors.add("Для показателя «" + indicator.name() + "» отсутствует подходящий норматив.");
                } else if (!standard.appliesOn(reading.date())) {
                    errors.add("Норматив показателя «" + indicator.name() + "» не действует на дату измерения.");
                }
                if (reading.date() == null || (sample.date() != null && reading.date().isBefore(sample.date()))) {
                    errors.add("Некорректная дата измерения в пробе " + sample.id() + ".");
                }
            }
        }
        return errors;
    }

    // Алгоритм 1: один словарь нормативов для всех проб контроля.
    Map<Sample, List<MeasurementResult>> compareWithStandards(List<Standard> standards) {
        Map<Integer, Standard> byId = new LinkedHashMap<>();
        for (Standard standard : standards) {
            byId.put(standard.id(), standard);
        }
        Map<Sample, List<MeasurementResult>> results = new LinkedHashMap<>();
        for (Sample sample : samples) {
            results.put(sample, sample.checkWaterQuality(byId));
        }
        return results;
    }

    Notice createNonconformityNotice(Map<Sample, List<MeasurementResult>> results, Map<String, Integer> repeated) {
        List<MeasurementResult> deviations = new ArrayList<>();
        for (List<MeasurementResult> sampleResults : results.values()) {
            for (MeasurementResult result : sampleResults) {
                if (!result.withinNorm()) {
                    deviations.add(result);
                }
            }
        }
        return deviations.isEmpty() ? null : new Notice(responsible, deviations, repeated);
    }

    Decision makeDecision(Map<Sample, List<MeasurementResult>> results, Notice notice) {
        if (!responsible.canApprove()) {
            throw new IllegalArgumentException("Сотрудник не уполномочен фиксировать решение.");
        }
        return new Decision(id, LocalDate.now(), responsible, results, notice);
    }
}
