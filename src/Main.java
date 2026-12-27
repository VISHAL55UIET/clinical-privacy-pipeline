import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

public class Main {
    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++)
            if (args[i].startsWith("--"))
                opts.put(args[i].substring(2), i + 1 < args.length && !args[i + 1].startsWith("--") ? args[++i] : "");
        if (!opts.containsKey("data")) {
            System.err.println("usage: run.sh <data-folder> [--serve 8080] [--out out]");
            System.exit(2);
        }
        Path out = Files.createDirectories(Path.of(opts.getOrDefault("out", "out")));
        Path dbFile = out.resolve("clinical.db");
        Files.deleteIfExists(dbFile);
        Connection db = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
        Map<String, Integer> report;
        try {
            Pseudonymizer ids = new Pseudonymizer(Path.of(opts.getOrDefault("key", ".pseudonym.key")));
            report = new Pipeline(db, Path.of(opts.get("data")), ids, true).run();
        } catch (Exception e) {
            db.close();
            Files.deleteIfExists(dbFile); // never leave a half-built or leaking store behind
            throw e;
        }
        db.setAutoCommit(true);
        StringBuilder text = new StringBuilder();
        report.forEach((k, v) -> text.append(k).append(" = ").append(v).append('\n'));
        Files.writeString(out.resolve("report.txt"), text);
        System.out.print(text);
        QueryService queries = new QueryService(db);
        System.out.println("RESEARCH ANSWER: " + queries.research());
        if (opts.containsKey("serve")) serve(queries, Integer.parseInt(opts.get("serve")));
        else db.close();
    }

    private static void serve(QueryService queries, int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/count", exchange -> {
            int status = 200;
            String body;
            try {
                Map<String, String> q = new HashMap<>();
                String raw = exchange.getRequestURI().getRawQuery();
                if (raw != null)
                    for (String pair : raw.split("&")) {
                        String[] kv = pair.split("=", 2);
                        q.put(kv[0], URLDecoder.decode(kv.length > 1 ? kv[1] : "", StandardCharsets.UTF_8));
                    }
                String result = queries.count(q);
                body = result.equals(QueryService.REFUSED)
                        ? "{\"refused\":\"result would expose a group under " + QueryService.MIN + "\"}"
                        : "{\"count\":" + result + "}";
            } catch (IllegalArgumentException e) {
                status = 400; body = "{\"error\":\"bad query\"}";
            } catch (SQLException e) {
                status = 500; body = "{\"error\":\"internal\"}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        System.out.println("Query API on http://127.0.0.1:" + port + "/count");
    }
}
