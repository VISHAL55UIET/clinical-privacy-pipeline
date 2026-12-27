import java.sql.*;
import java.util.*;

/** Demo helper: finds two queries that are each safe alone but together would isolate under 10 people. */
public class FindAttack {
    public static void main(String[] args) throws Exception {
        String[][] labs = {{"39156-5", "15", "0.5"}, {"4548-4", "3", "0.1"}, {"8480-6", "90", "1"}};
        try (Connection db = DriverManager.getConnection("jdbc:sqlite:out/clinical.db")) {
            for (String[] lab : labs) {
                double start = Double.parseDouble(lab[1]), step = Double.parseDouble(lab[2]);
                for (int i = 0; i < 200; i++) {
                    Map<String, String> a = query(lab[0], start + i * step), b = query(lab[0], start + (i + 1) * step);
                    String alone = fresh(db).count(b);
                    QueryService both = fresh(db);
                    String first = both.count(a);
                    if (!first.equals(QueryService.REFUSED) && !alone.equals(QueryService.REFUSED)
                            && both.count(b).equals(QueryService.REFUSED)) {
                        System.out.println("\nAttack found. Restart Main, then open in this order:");
                        System.out.println("1) " + url(a) + "   -> " + first);
                        System.out.println("2) " + url(b) + "   -> refused (alone it would be " + alone + ")");
                        return;
                    }
                }
            }
            System.out.println("No pair found for these lab codes");
        }
    }

    /** Same starting history as the running server. */
    private static QueryService fresh(Connection db) throws SQLException {
        QueryService q = new QueryService(db);
        q.research();
        return q;
    }

    private static Map<String, String> query(String lab, double value) {
        return Map.of("lab", lab, "op", "gt", "value", String.format(Locale.ROOT, "%.1f", value));
    }

    private static String url(Map<String, String> q) {
        return "http://127.0.0.1:8080/count?lab=" + q.get("lab") + "&op=gt&value=" + q.get("value");
    }
}