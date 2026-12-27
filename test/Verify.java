import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Second, independent computation of the research answer straight from the raw CSVs. Run: Verify <data-folder> */
public class Verify {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        Map<String, LocalDate> birth = new HashMap<>(), firstMetformin = new HashMap<>();
        Set<String> diabetic = new HashSet<>(), answer = new HashSet<>();
        try (Csv c = new Csv(dir.resolve("patients.csv"))) {
            while (c.next()) birth.put(c.get("Id"), day(c.get("BIRTHDATE")));
        }
        try (Csv c = new Csv(dir.resolve("conditions.csv"))) {
            while (c.next()) if (c.get("CODE").equals("44054006")) diabetic.add(c.get("PATIENT"));
        }
        try (Csv c = new Csv(dir.resolve("medications.csv"))) {
            while (c.next())
                if (c.get("DESCRIPTION").toLowerCase().contains("metformin"))
                    firstMetformin.merge(c.get("PATIENT"), day(c.get("START")), (a, b) -> a.isBefore(b) ? a : b);
        }
        try (Csv c = new Csv(dir.resolve("observations.csv"))) {
            while (c.next()) {
                String id = c.get("PATIENT");
                LocalDate first = firstMetformin.get(id);
                if (first == null || !c.get("CODE").equals("4548-4") || c.get("VALUE").isEmpty()) continue;
                if (birth.containsKey(id) && diabetic.contains(id)
                        && Period.between(birth.get(id), first).getYears() >= 18
                        && day(c.get("DATE")).isAfter(first) && Double.parseDouble(c.get("VALUE")) > 5.7)
                    answer.add(id);
            }
        }
        System.out.println("INDEPENDENT ANSWER: " + answer.size());
    }

    private static LocalDate day(String s) { return LocalDate.parse(s.substring(0, 10)); }
}