import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

final class Rules {
    static final String HBA1C = "4548-4";
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}([T ].*)?");

    private Rules() {}

    static LocalDate date(String s) {
        if (!DATE.matcher(s).matches()) return null;
        try { return LocalDate.parse(s.substring(0, 10)); }
        catch (DateTimeParseException e) { return null; }
    }

    static String genericDrug(String description) {
        String s = description.toLowerCase(Locale.ROOT)
                .replaceAll("\\[.*?]", " ")
                .replaceAll("\\b\\d+\\s*(hr|day)\\b", " ");
        Set<String> parts = new TreeSet<>();
        for (String p : s.split(" / |\\{|}")) {
            String name = p.replaceFirst("^[\\s\\d.,()]*(\\s*(ml|mg|actuat)\\s+)?", "")
                    .split("\\d")[0]
                    .replaceAll("\\b(hydrochloride|hcl|extended release|delayed release|oral|tablet|capsule|solution|injection)\\b", " ")
                    .replaceAll("[^a-z\\- ]", " ").replaceAll("\\s+", " ").trim();
            if (!name.isEmpty()) parts.add(name);
        }
        return String.join(" / ", parts);
    }

    record Measure(double value, String unit) {}

    static Measure canonical(String code, double value, String unit) {
        if (unit.equals("[iU]/L")) return new Measure(value, "U/L");
        if (code.equals("33914-3") && unit.equals("mL/min")) return new Measure(value, "mL/min/{1.73_m2}");
        if (code.equals("10834-0") && unit.equals("g/dL")) return new Measure(value * 10, "g/L");
        return new Measure(value, unit);
    }

    static Double hba1cPercent(double value, String unit) {
        double pct;
        if (unit.equals("%")) pct = value;
        else if (unit.equalsIgnoreCase("mmol/mol")) pct = 0.09148 * value + 2.152;
        else return null;
        return pct >= 2 && pct <= 25 ? pct : null;
    }
}