import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Streaming CSV reader (quoted fields, embedded commas and newlines). Columns are found by name. */
final class Csv implements Closeable {
    private final PushbackReader in;
    private final Map<String, Integer> header = new HashMap<>();
    private List<String> row;
    private int record = 1;

    Csv(Path file, String... required) throws IOException {
        in = new PushbackReader(Files.newBufferedReader(file, StandardCharsets.UTF_8), 1);
        List<String> h = read();
        if (h == null) throw new IOException(file.getFileName() + " is empty");
        for (int i = 0; i < h.size(); i++) header.put(h.get(i).replace("\uFEFF", "").trim(), i);
        for (String c : required)
            if (!header.containsKey(c)) throw new IOException(file.getFileName() + " lacks column " + c);
    }

    boolean next() throws IOException {
        row = read();
        if (row != null) record++;
        return row != null;
    }

    int record() { return record; }
    boolean malformed() { return row.size() != header.size(); }
    String raw() { return String.join("\u0001", row); }

    String get(String column) {
        Integer i = header.get(column);
        return i == null || i >= row.size() ? "" : row.get(i).trim();
    }

    private List<String> read() throws IOException {
        int c = in.read();
        while (c == '\n' || c == '\r') c = in.read();
        if (c == -1) return null;
        List<String> out = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (; c != -1; c = in.read()) {
            if (quoted) {
                if (c != '"') { field.append((char) c); continue; }
                int n = in.read();
                if (n == '"') field.append('"');
                else { quoted = false; if (n != -1) in.unread(n); }
            } else if (c == '"') quoted = true;
            else if (c == ',') { out.add(field.toString()); field.setLength(0); }
            else if (c == '\n') break;
            else if (c != '\r') field.append((char) c);
        }
        out.add(field.toString());
        return out;
    }

    @Override public void close() throws IOException { in.close(); }
}
