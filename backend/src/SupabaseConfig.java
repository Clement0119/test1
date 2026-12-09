// ==================== SupabaseConfig.java ====================
// Reads the optional Supabase settings from config.txt (or, when absent
// there, the committed defaults in config.example.txt — they carry the
// team's public Supabase project so a fresh clone syncs out of the box),
// using the same tolerant key=value parsing style as AIHelper (blank
// lines skipped, values trimmed, missing file fine). The whole class
// never throws: no config at all, half-configured keys, or an unreadable
// file all resolve to enabled() == false, and the app then runs purely
// file-based (the original WIX1002 behaviour).
public final class SupabaseConfig {
    private final String url;
    private final String anonKey;

    // Package-visible so OfflineSyncTest can build a stub config without
    // touching config.txt or the network.
    SupabaseConfig(String url, String anonKey) {
        this.url = url;
        this.anonKey = anonKey;
    }

    // Parses config.txt once. When config.txt has no SUPABASE_URL line (no
    // file at all, or one that only holds the ILMU API_KEY), the committed
    // defaults in config.example.txt apply - the team's public Supabase
    // project, so sync works out of the box. A SUPABASE_URL line in
    // config.txt always wins; "SUPABASE_URL=" (empty) turns sync off.
    public static SupabaseConfig load() {
        String url = readValue("SUPABASE_URL");
        String key = readValue("SUPABASE_ANON_KEY");
        // Per-key fallback: a config.txt that only holds the ILMU API_KEY
        // must not switch sync off. A SUPABASE_URL= line (even empty) in
        // config.txt still wins, and an empty one is the way to turn off.
        if (url == null) {
            url = readValueFrom("config.example.txt", "SUPABASE_URL");
            if (key == null) {
                key = readValueFrom("config.example.txt", "SUPABASE_ANON_KEY");
            }
        }
        return new SupabaseConfig(url == null ? "" : url, key == null ? "" : key);
    }

    // True only when both keys are present and the URL looks like a real
    // project URL; anything else keeps the sync layer switched off.
    public boolean enabled() {
        return url.startsWith("https://")
                && url.indexOf('.', 8) > 8          // host has a domain part
                && !url.contains("PASTE")
                && !anonKey.isEmpty()
                && !anonKey.contains("PASTE");
    }

    public String url() { return url; }
    public String anonKey() { return anonKey; }

    // key=value lookup over config.txt: null when the file or the key is
    // missing. '#' comment lines and blanks are skipped like AIHelper.
    private static String readValue(String key) {
        return readValueFrom("config.txt", key);
    }

    // Same lookup for any file (config.txt or the committed
    // config.example.txt defaults).
    private static String readValueFrom(String fileName, String key) {
        java.io.File file = new java.io.File(fileName);
        if (!file.exists()) {
            return null;
        }
        java.io.BufferedReader reader = null;
        try {
            reader = new java.io.BufferedReader(new java.io.FileReader(file));
            String line = reader.readLine();
            while (line != null) {
                line = line.trim();
                if (line.startsWith(key + "=")) {
                    return line.substring(key.length() + 1).trim();
                }
                line = reader.readLine();
            }
            return null;
        } catch (Exception e) {
            return null;                       // unreadable config = disabled
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) { }
            }
        }
    }
}
