import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Ingests the four files into SQLite, keeping only allow-listed, de-identified fields. */
final class Pipeline {
    private record Patient(String pid, LocalDate birth, int shift) {}
    private interface Handler { String load(Csv row) throws SQLException; }

    private final Connection db;
    private final Path data;
    private final Pseudonymizer ids;
    private final boolean shiftDates;
    private final Map<String, Patient> patients = new HashMap<>();
    private final Set<String> identifiers = new HashSet<>(), names = new HashSet<>();
    private final Map<String, Integer> report = new TreeMap<>();
    private PreparedStatement reject;

    Pipeline(Connection db, Path data, Pseudonymizer ids, boolean shiftDates) {
        this.db = db; this.data = data; this.ids = ids; this.shiftDates = shiftDates;
    }

    Map<String, Integer> run() throws SQLException, IOException, GeneralSecurityException {
        db.setAutoCommit(false);
        try (Statement s = db.createStatement()) {
            for (String ddl : new String[] {
                    "CREATE TABLE patient(pid TEXT PRIMARY KEY, gender TEXT, name_token TEXT, address_token TEXT, ssn_token TEXT, drivers_token TEXT, passport_token TEXT)",
                    "CREATE TABLE condition_(pid TEXT, code TEXT, start TEXT, stop TEXT)",
                    "CREATE TABLE medication(pid TEXT, code TEXT, drug TEXT, start TEXT, stop TEXT, age_at_start INTEGER)",
                    "CREATE TABLE observation(pid TEXT, code TEXT, day TEXT, value REAL, unit TEXT, record INTEGER)",
                    "CREATE TABLE rejected(file TEXT, record INTEGER, reason TEXT)"}) s.execute(ddl);
        }
        reject = db.prepareStatement("INSERT INTO rejected VALUES(?,?,?)");
        loadPatients();
        loadConditions();
        loadMedications();
        loadObservations();
        reject.executeBatch();
        unifyUnits();
        try (Statement s = db.createStatement()) {
            s.execute("CREATE INDEX i1 ON condition_(code, pid)");
            s.execute("CREATE INDEX i2 ON medication(drug, pid)");
            s.execute("CREATE INDEX i3 ON observation(code, pid, day)");
        }
        scanForLeaks();
        db.commit();
        return report;
    }

    private void count(String key) { report.merge(key, 1, Integer::sum); }

    private void reject(String file, int record, String reason) throws SQLException {
        reject.setString(1, file); reject.setInt(2, record); reject.setString(3, reason);
        reject.addBatch();
        count(file + (reason.equals("exact_duplicate") ? ".removed." : ".rejected.") + reason);
    }

    /** Logs a repaired field on a row that is still loaded. */
    private void note(String file, int record, String what) throws SQLException {
        reject.setString(1, file); reject.setInt(2, record); reject.setString(3, what);
        reject.addBatch();
        count(file + ".kept." + what);
    }

    /** Common loop: every input record ends up loaded, rejected or removed; this is verified. */
    private void load(String file, Handler handler, String... columns) throws SQLException, IOException, GeneralSecurityException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        Set<String> seen = new HashSet<>();
        int input = 0, loaded = 0, dropped = 0;
        try (Csv csv = new Csv(data.resolve(file + ".csv"), columns)) {
            while (csv.next()) {
                input++;
                String reason;
                if (csv.malformed()) reason = "wrong_column_count";
                else if (!seen.add(Base64.getEncoder().encodeToString(sha.digest(csv.raw().getBytes(java.nio.charset.StandardCharsets.UTF_8))))) reason = "exact_duplicate";
                else reason = handler.load(csv);
                if (reason == null) loaded++;
                else { dropped++; reject(file, csv.record(), reason); }
            }
        }
        if (input != loaded + dropped) throw new IllegalStateException(file + ": rows do not reconcile");
        report.put(file + ".input", input);
        report.put(file + ".loaded", loaded);
    }

    private void remember(Set<String> into, String... values) {
        for (String v : values) if (v.length() >= 3) into.add(v);
    }

    private void loadPatients() throws SQLException, IOException, GeneralSecurityException {
        try (PreparedStatement ins = db.prepareStatement("INSERT INTO patient VALUES(?,?,?,?,?,?,?)")) {
            load("patients", r -> {
                String id = r.get("Id");
                remember(identifiers, id, r.get("SSN"), r.get("DRIVERS"), r.get("PASSPORT"), r.get("ADDRESS"));
                remember(names, r.get("FIRST"), r.get("LAST"), r.get("MAIDEN"));
                if (id.isEmpty()) return "blank_patient_id";
                if (patients.containsKey(id)) return "conflicting_patient_id";
                LocalDate birth = Rules.date(r.get("BIRTHDATE"));
                if (birth == null || birth.isAfter(LocalDate.now())) return "invalid_birthdate";
                Patient p = new Patient(ids.token("P", id), birth, shiftDates ? ids.shiftDays(id) : 0);
                patients.put(id, p);
                String gender = r.get("GENDER");
                String name = (r.get("FIRST") + " " + r.get("LAST")).trim();
                String address = String.join("|", r.get("ADDRESS"), r.get("CITY"), r.get("ZIP"));
                set(ins, p.pid, gender.matches("[MF]") ? gender : null, ids.token("N", name), ids.token("A", address),
                        ids.token("S", r.get("SSN")), ids.token("D", r.get("DRIVERS")), ids.token("X", r.get("PASSPORT")));
                return null;
            }, "Id", "BIRTHDATE");
        }
    }

    /** Checks shared by the three event files; returns a rejection reason or null. */
    private String check(Patient p, LocalDate start, String code) {
        if (p == null) return "unknown_patient";
        if (!code.matches("[0-9A-Za-z-]{1,20}")) return "blank_or_invalid_code";
        if (start == null) return "invalid_or_blank_date";
        if (start.isBefore(p.birth)) return "date_before_birth";
        if (start.isAfter(LocalDate.now())) return "date_in_future";
        return null;
    }

    private String shifted(LocalDate d, Patient p) { return d == null ? null : d.plusDays(p.shift).toString(); }

    private void loadConditions() throws SQLException, IOException, GeneralSecurityException {
        try (PreparedStatement ins = db.prepareStatement("INSERT INTO condition_ VALUES(?,?,?,?)")) {
            load("conditions", r -> {
                Patient p = patients.get(r.get("PATIENT"));
                LocalDate start = Rules.date(r.get("START")), stop = Rules.date(r.get("STOP"));
                String reason = check(p, start, r.get("CODE"));
                if (reason != null) return reason;
                if (r.get("STOP").isEmpty()) count("conditions.kept.blank_stop_means_ongoing");
                else if (stop == null || stop.isBefore(start)) { note("conditions", r.record(), "invalid_stop_cleared"); stop = null; }
                set(ins, p.pid, r.get("CODE"), shifted(start, p), shifted(stop, p));
                return null;
            }, "PATIENT", "CODE", "START", "STOP");
        }
    }

    private void loadMedications() throws SQLException, IOException, GeneralSecurityException {
        try (PreparedStatement ins = db.prepareStatement("INSERT INTO medication VALUES(?,?,?,?,?,?)")) {
            load("medications", r -> {
                Patient p = patients.get(r.get("PATIENT"));
                LocalDate start = Rules.date(r.get("START")), stop = Rules.date(r.get("STOP"));
                String reason = check(p, start, r.get("CODE"));
                if (reason != null) return reason;
                String drug = Rules.genericDrug(r.get("DESCRIPTION"));
                if (drug.isEmpty()) return "blank_drug_name";
                if (r.get("STOP").isEmpty()) count("medications.kept.blank_stop_means_ongoing");
                else if (stop == null || stop.isBefore(start)) { note("medications", r.record(), "invalid_stop_cleared"); stop = null; }
                // Age is taken from the true dates: leap days can change it after shifting.
                int age = Math.min(Period.between(p.birth, start).getYears(), 90);
                set(ins, p.pid, r.get("CODE"), drug, shifted(start, p), shifted(stop, p), age);
                return null;
            }, "PATIENT", "CODE", "DESCRIPTION", "START", "STOP");
        }
    }

    private void loadObservations() throws SQLException, IOException, GeneralSecurityException {
        try (PreparedStatement ins = db.prepareStatement("INSERT INTO observation VALUES(?,?,?,?,?,?)")) {
            load("observations", r -> {
                Patient p = patients.get(r.get("PATIENT"));
                LocalDate day = Rules.date(r.get("DATE"));
                String code = r.get("CODE"), unit = r.get("UNITS");
                String reason = check(p, day, code);
                if (reason != null) return reason;
                if (r.get("VALUE").isEmpty()) return "blank_value";
                double value;
                try { value = Double.parseDouble(r.get("VALUE")); }
                catch (NumberFormatException e) { return "non_numeric_value_not_retained"; }
                if (!Double.isFinite(value)) return "non_finite_value";
                if (code.equals(Rules.HBA1C)) {
                    Double pct = Rules.hba1cPercent(value, unit);
                    if (pct == null) return "bad_hba1c_unit_or_range";
                    if (!unit.equals("%")) count("observations.converted.hba1c_to_percent");
                    value = pct; unit = "%";
                }
                Rules.Measure m = Rules.canonical(code, value, unit);
                if (!m.unit().equals(unit)) count("observations.converted.unit." + code + " [" + unit + " to " + m.unit() + "]");
                value = m.value(); unit = m.unit();
                if (!unit.matches("[\\x20-\\x7e]{0,30}")) return "invalid_unit";
                set(ins, p.pid, code, shifted(day, p), value, unit, r.record());
                return null;
            }, "PATIENT", "CODE", "DATE", "VALUE", "UNITS");
        }
    }

    /** One unit per test: rows that disagree with the most common unit of their code are removed, not guessed. */
    private void unifyUnits() throws SQLException {
        String minority = """
            WITH n AS (SELECT code, unit, COUNT(*) c FROM observation GROUP BY code, unit),
                 main AS (SELECT code, unit, ROW_NUMBER() OVER (PARTITION BY code ORDER BY c DESC, unit) k FROM n)
            SELECT o.rowid FROM observation o JOIN main m ON m.code = o.code AND m.k = 1 WHERE o.unit <> m.unit""";
        try (Statement s = db.createStatement()) {
            try (ResultSet rs = s.executeQuery("SELECT code, unit, COUNT(*) FROM observation WHERE rowid IN ("
                    + minority + ") GROUP BY code, unit")) {
                while (rs.next())
                    report.put("detail.minority_unit." + rs.getString(1) + " [" + rs.getString(2) + "]", rs.getInt(3));
            }
            s.execute("INSERT INTO rejected SELECT 'observations', record, 'minority_unit' FROM observation WHERE rowid IN ("
                    + minority + ")");
            int removed = s.executeUpdate("DELETE FROM observation WHERE rowid IN (" + minority + ")");
            if (removed > 0) {
                report.put("observations.rejected.minority_unit", removed);
                report.merge("observations.loaded", -removed, Integer::sum);
            }
        }
    }

    /** Fails the run if any raw identifier or name appears in a text value of the output store. */
    private void scanForLeaks() throws SQLException {
        String[] columns = {"patient.pid", "patient.gender", "patient.name_token", "patient.address_token",
                "condition_.code", "medication.code", "medication.drug", "observation.code", "observation.unit", "rejected.reason"};
        try (Statement s = db.createStatement()) {
            for (String column : columns) {
                String[] t = column.split("\\.");
                try (ResultSet rs = s.executeQuery("SELECT DISTINCT " + t[1] + " FROM " + t[0])) {
                    while (rs.next()) {
                        String v = rs.getString(1);
                        if (v == null) continue;
                        if (identifiers.stream().anyMatch(v::contains)
                                || Arrays.stream(v.split("[^\\p{L}\\p{N}]+")).anyMatch(w -> names.stream().anyMatch(w::equalsIgnoreCase)))
                            throw new IllegalStateException("Identifier found in " + column + "; run aborted");
                    }
                }
            }
        }
        report.put("leak_scan.hits", 0);
    }

    private static void set(PreparedStatement ps, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) ps.setObject(i + 1, values[i]);
        ps.executeUpdate();
    }
}