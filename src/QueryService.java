import java.sql.*;
import java.util.*;

/** Count-only queries with a minimum cell size and a differencing guard. */
final class QueryService {
    static final int MIN = 10;
    static final String REFUSED = "refused";
    private final Connection db;
    private final List<Set<String>> released = new ArrayList<>();

    QueryService(Connection db) { this.db = db; }

    /** Filters are ANDed. Keys: diagnosis, drug, lab (with op gt|lt and value). */
    synchronized String count(Map<String, String> q) throws SQLException {
        if (q.isEmpty() || !Set.of("diagnosis", "drug", "lab", "op", "value").containsAll(q.keySet()))
            throw new IllegalArgumentException("use diagnosis, drug, or lab with op and value");
        List<String> parts = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (q.containsKey("diagnosis")) { parts.add("SELECT pid FROM condition_ WHERE code = ?"); args.add(q.get("diagnosis")); }
        if (q.containsKey("drug")) { // combination products are stored as "a / b", so match any one ingredient
            parts.add("SELECT pid FROM medication WHERE ' / ' || drug || ' / ' LIKE '% / ' || ? || ' / %'"); args.add(q.get("drug").toLowerCase(Locale.ROOT)); }
        if (q.containsKey("lab")) {
            String op = switch (q.getOrDefault("op", "")) {
                case "gt" -> ">"; case "lt" -> "<";
                default -> throw new IllegalArgumentException("op must be gt or lt");
            };
            double value = Double.parseDouble(q.getOrDefault("value", ""));
            parts.add("SELECT pid FROM observation WHERE code = ? AND value " + op + " ?");
            args.add(q.get("lab")); args.add(value);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("no filter given");
        return guard(cohort(String.join(" INTERSECT ", parts), args));
    }

    /** The hackathon research question. */
    synchronized String research() throws SQLException {
        return guard(cohort("""
            WITH first AS (SELECT pid, MIN(start) AS day, age_at_start AS age FROM medication
                           WHERE drug LIKE '%metformin%' GROUP BY pid)
            SELECT f.pid FROM first f
            WHERE f.age >= 18
              AND EXISTS (SELECT 1 FROM condition_ c WHERE c.pid = f.pid AND c.code = '44054006')
              AND EXISTS (SELECT 1 FROM observation o WHERE o.pid = f.pid AND o.code = '4548-4'
                          AND o.day > f.day AND o.value > 5.7)""", List.of()));
    }

    private Set<String> cohort(String sql, List<Object> args) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            for (int i = 0; i < args.size(); i++) ps.setObject(i + 1, args.get(i));
            Set<String> out = new HashSet<>();
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) out.add(rs.getString(1)); }
            return out;
        }
    }

    private int total() throws SQLException {
        try (Statement s = db.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM patient")) {
            return rs.getInt(1);
        }
    }

    private String guard(Set<String> now) throws SQLException {
        if (now.size() < MIN) return refuse("the group itself is under " + MIN);
        if (small(total() - now.size())) return refuse("everyone outside the group is under " + MIN);
        for (Set<String> old : released)
            if (small(minus(now, old)) || small(minus(old, now)))
                return refuse("differencing: comparison with an earlier answer isolates under " + MIN);
        released.add(now);
        return String.valueOf(now.size());
    }

    /** The reason goes to the operator's console only; the caller always gets the same refusal. */
    private static String refuse(String reason) {
        System.out.println("REFUSED: " + reason);
        return REFUSED;
    }

    private static boolean small(int n) { return n > 0 && n < MIN; }

    private static int minus(Set<String> a, Set<String> b) {
        int n = 0;
        for (String x : a) if (!b.contains(x)) n++;
        return n;
    }
}