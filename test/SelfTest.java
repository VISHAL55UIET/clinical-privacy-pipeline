import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Builds a small synthetic folder with deliberately bad rows and checks each response. */
public class SelfTest {
    static int failures = 0;

    static void check(String name, Object expected, Object actual) {
        boolean ok = Objects.equals(expected, actual);
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " expected=" + expected + " got=" + actual));
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("clinical");
        StringBuilder p = new StringBuilder("Id,BIRTHDATE,SSN,FIRST,LAST,ADDRESS,CITY,ZIP,GENDER\n");
        StringBuilder c = new StringBuilder("START,STOP,PATIENT,CODE\n");
        StringBuilder m = new StringBuilder("START,STOP,PATIENT,CODE,DESCRIPTION\n");
        StringBuilder o = new StringBuilder("DATE,PATIENT,CODE,VALUE,UNITS\n");
        for (int i = 0; i < 30; i++) {
            p.append("raw-id-" + i + ",1970-03-01,999-00-" + (1000 + i) + ",Zed" + i + ",Qux" + i + ",\"" + i + " Main St, Apt 1\",Town,000,F\n");
        }
        // patients 30-39 have no events, so the complement of the answer is not a small group
        for (int i = 30; i < 40; i++)
            p.append("raw-id-" + i + ",1980-01-01,999-11-" + (1000 + i) + ",Zed" + i + ",Qux" + i + ",x" + i + " Road,Town,000,M\n");
        for (int i = 0; i < 30; i++) {
            c.append("2000-01-01,,raw-id-" + i + ",44054006\n");
            m.append("2010-05-05T23:00:00Z,,raw-id-" + i + ",860975,24 HR Metformin hydrochloride 500 MG Extended Release Oral Tablet\n");
            // patients 0-19 are tested on a later day; 20-29 only on the same day
            o.append((i < 20 ? "2010-05-06" : "2010-05-05") + "T01:00:00Z,raw-id-" + i + ",4548-4," + (i < 5 ? 9.0 : 6.0) + ",%\n");
        }
        o.append("2011-01-01,raw-id-25,4548-4,53,mmol/mol\n");   // other unit: converted (about 7.0 %)
        o.append("2011-01-01,raw-id-26,4548-4,140,mg/dL\n");     // wrong unit
        o.append("2011-02-30,raw-id-27,4548-4,8,%\n");           // impossible date
        o.append("2011-01-01,nobody,4548-4,8,%\n");              // unknown patient
        o.append("2011-01-01,raw-id-28,4548-4,,%\n");            // blank value
        o.append("2010-05-06T01:00:00Z,raw-id-0,4548-4,9.0,%\n"); // repeated row
        Files.writeString(dir.resolve("patients.csv"), p);
        Files.writeString(dir.resolve("conditions.csv"), c);
        Files.writeString(dir.resolve("medications.csv"), m);
        Files.writeString(dir.resolve("observations.csv"), o);

        for (boolean shift : new boolean[] {false, true}) {
            try (Connection db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
                Map<String, Integer> r = new Pipeline(db, dir, new Pseudonymizer(dir.resolve("key")), shift).run();
                QueryService q = new QueryService(db);
                check("research answer, shift=" + shift, "21", q.research());
                if (!shift) continue;
                check("wrong unit rejected", 1, r.get("observations.rejected.bad_hba1c_unit_or_range"));
                check("other unit converted", 1, r.get("observations.converted.hba1c_to_percent"));
                check("impossible date rejected", 1, r.get("observations.rejected.invalid_or_blank_date"));
                check("unknown patient rejected", 1, r.get("observations.rejected.unknown_patient"));
                check("blank value rejected", 1, r.get("observations.rejected.blank_value"));
                check("duplicate removed", 1, r.get("observations.removed.exact_duplicate"));
                QueryService api = new QueryService(db);
                try (Statement s = db.createStatement()) { s.execute("UPDATE medication SET drug = 'glipizide / metformin'"); }
                check("combination drug found by ingredient", "30", new QueryService(db).count(Map.of("drug", "metformin")));
                check("small group refused", QueryService.REFUSED, api.count(Map.of("lab", "4548-4", "op", "gt", "value", "8")));
                check("broad query allowed", "30", api.count(Map.of("diagnosis", "44054006")));
                // 25 is large enough alone, but 30 - 25 would reveal 5 people
                check("differencing refused", QueryService.REFUSED, api.count(Map.of("lab", "4548-4", "op", "lt", "value", "6.5")));
            }
        }
        check("IU/L is U/L", "U/L", Rules.canonical("1742-6", 20, "[iU]/L").unit());
        check("globulin g/dL to g/L", 25.0, Rules.canonical("10834-0", 2.5, "g/dL").value());
        check("metformin generic name", "metformin", Rules.genericDrug("metFORMIN hydrochloride 500 MG Oral Tablet [Brand]"));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}