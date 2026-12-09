import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;

// ==================== SyncJournal.java ====================
// The offline sync queue: one plain text file, one line per pending
// change, appended by ApiServer request threads and consumed by the
// SyncManager heartbeat thread. Line format (4 fields, pipe-separated):
//
//     table|rowId|jsonRow|photoFile
//
// A '|' inside jsonRow or photoFile is written as '\p' (escapePipe) and
// restored on read (unescapePipe), so split("\\|", -1) always yields
// exactly 4 fields. An empty jsonRow means "delete this row".
//
// Crash-safe by design: nothing is cached in memory - size()/next()
// re-read the file, and consumption works by rewriting the file without
// the first pending line (append-only writes, rewrite-on-consume).
public class SyncJournal {
    private final File file;

    public SyncJournal(String path) {
        this.file = new File(path);
    }

    /** One queued change. jsonRow == "" means a delete. */
    public static final class JournalEntry {
        public final String table;
        public final String rowId;
        public final String jsonRow;
        public final String photoFile;

        JournalEntry(String table, String rowId, String jsonRow, String photoFile) {
            this.table = table;
            this.rowId = rowId;
            this.jsonRow = jsonRow;
            this.photoFile = photoFile;
        }
    }

    // Thread-safe append (synchronized so concurrent ApiServer writes
    // never interleave characters on one line).
    public synchronized void append(String table, String rowId,
            String jsonRow, String photoFile) {
        PrintWriter writer = null;
        try {
            writer = new PrintWriter(new FileWriter(file, true));
            writer.println(escapePipe(table) + "|" + escapePipe(rowId) + "|"
                    + escapePipe(jsonRow == null ? "" : jsonRow) + "|"
                    + escapePipe(photoFile == null ? "" : photoFile));
        } catch (Exception e) {
            System.err.println("Warning: could not append to sync journal - "
                    + e.getMessage());
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
    }

    /** Number of pending entries (re-reads the file every call). */
    public synchronized int size() {
        return readAll().length;
    }

    /** Oldest pending entry, or null when the journal is empty. */
    public synchronized JournalEntry peek() {
        String[] lines = readAll();
        if (lines.length == 0) {
            return null;
        }
        return parse(lines[0]);
    }

    /**
     * Removes the oldest entry (the one peek() just returned) and
     * rewrites the file without it. Returns true when an entry was
     * removed.
     */
    public synchronized boolean removeFirst() {
        String[] lines = readAll();
        if (lines.length == 0) {
            return false;
        }
        rewrite(lines, 1);
        return true;
    }

    /** Drops every pending entry (used by tests and full-reset flows). */
    public synchronized void clearAll() {
        rewrite(new String[0], 0);
    }

    // ---------------- internals ----------------

    // Every non-blank line, oldest first. Plain array grown by copying
    // (no java.util collections in backend/, per the WIX1002 rules).
    private String[] readAll() {
        String[] lines = new String[16];
        int count = 0;
        if (!file.exists()) {
            return new String[0];
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(file));
            String line = reader.readLine();
            while (line != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    if (count == lines.length) {
                        String[] bigger = new String[lines.length * 2];
                        for (int k = 0; k < count; k++) {
                            bigger[k] = lines[k];
                        }
                        lines = bigger;
                    }
                    lines[count++] = line;
                }
                line = reader.readLine();
            }
        } catch (Exception e) {
            System.err.println("Warning: could not read sync journal - "
                    + e.getMessage());
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) { }
            }
        }
        String[] exact = new String[count];
        for (int k = 0; k < count; k++) {
            exact[k] = lines[k];
        }
        return exact;
    }

    // Rewrites the file with lines[from..] (from = 1 drops the oldest).
    private void rewrite(String[] lines, int from) {
        PrintWriter writer = null;
        try {
            writer = new PrintWriter(new FileWriter(file, false));
            for (int i = from; i < lines.length; i++) {
                writer.println(lines[i]);
            }
        } catch (Exception e) {
            System.err.println("Warning: could not rewrite sync journal - "
                    + e.getMessage());
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
    }

    static JournalEntry parse(String line) {
        String[] parts = line.split("\\|", -1);
        if (parts.length != 4) {
            // A corrupted line is dropped, never allowed to kill the loop.
            System.err.println("Warning: skipping bad sync journal line: " + line);
            return null;
        }
        return new JournalEntry(unescapePipe(parts[0]), unescapePipe(parts[1]),
                unescapePipe(parts[2]), unescapePipe(parts[3]));
    }

    static String escapePipe(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("|", "\\p");
    }

    static String unescapePipe(String value) {
        if (value == null || value.isEmpty()) {
            return value == null ? "" : value;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(i + 1);
                if (next == 'p') {
                    sb.append('|');
                    i++;
                    continue;
                }
                if (next == '\\') {
                    sb.append('\\');
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
