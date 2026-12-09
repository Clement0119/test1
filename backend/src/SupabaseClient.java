import exceptions.SupabaseUnavailableException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

// ==================== SupabaseClient.java ====================
// Thin REST client for the Supabase cloud (PostgREST + Storage APIs),
// written with Java's built-in HttpClient only - no external libraries,
// matching the WIX1002 course constraints. The JSON reader/writer below
// handles exactly the shapes this app sends and receives: objects,
// arrays, strings (with standard escapes), numbers, true/false/null.
//
// Every method either returns a value or throws SupabaseUnavailableException;
// the SyncManager turns that exception into a local journal entry, so the
// app keeps working offline.
public class SupabaseClient {
    private final String baseUrl;      // e.g. https://abcd1234.supabase.co
    private final String anonKey;
    private final HttpClient http;

    public SupabaseClient(SupabaseConfig config) {
        this.baseUrl = config.url().endsWith("/")
                ? config.url().substring(0, config.url().length() - 1)
                : config.url();
        this.anonKey = config.anonKey();
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    // Cheap liveness probe for the heartbeat: true when the REST root
    // answers any HTTP status within the timeout. Never throws.
    public boolean reachable() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/rest/v1/users?select=user_id&limit=1"))
                    .timeout(Duration.ofSeconds(2))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer " + anonKey)
                    .GET()
                    .build();
            http.send(request, HttpResponse.BodyHandlers.ofString());
            return true;                       // any response = server reachable
        } catch (Exception e) {
            return false;
        }
    }

    // Inserts-or-updates one row by primary key (Prefer: merge-duplicates
    // makes POST behave as upsert). jsonRow is a complete row object.
    public void upsert(String table, String jsonRow) throws SupabaseUnavailableException {
        send("POST", "/rest/v1/" + table,
                jsonRow, "application/json", "resolution=merge-duplicates", null);
    }

    // Deletes one row by primary key. Only used if a delete ever enters
    // the journal; the normal app flow updates rows instead. Deletes by
    // the table's primary key column (all four sync tables use *_id, not
    // a generic "id" column).
    public void delete(String table, String rowId) throws SupabaseUnavailableException {
        String pk = "trash_logs".equals(table) ? "log_id"
                : ("events".equals(table) ? "event_id"
                : ("spots".equals(table) ? "spot_id" : "user_id"));
        send("DELETE", "/rest/v1/" + table + "?" + pk + "=eq." + urlEncode(rowId),
                null, null, null, null);
    }

    // GETs rows as a grid of raw string values (JSON null -> "").
    // columnsCsv e.g. "user_id,name,points"; filter e.g.
    // "updated_at=gt.2026-12-01T00:00:00Z&order=updated_at.asc" or "".
    public String[][] select(String table, String columnsCsv, String filter)
            throws SupabaseUnavailableException {
        String path = "/rest/v1/" + table + "?select=" + urlEncode(columnsCsv);
        if (filter != null && !filter.isEmpty()) {
            path += "&" + filter;
        }
        String body = send("GET", path, null, null, null, null);
        Object parsed = Json.parse(body);
        if (!(parsed instanceof Json.JsonArray)) {
            return new String[0][];
        }
        Json.JsonArray rows = (Json.JsonArray) parsed;
        // PostgREST answers an array of row OBJECTS keyed by column name;
        // cells come back in the requested columnsCsv order.
        String[] columns = columnsCsv.split(",");
        String[][] out = new String[rows.size()][];
        for (int r = 0; r < rows.size(); r++) {
            Object rowValue = rows.get(r);
            if (!(rowValue instanceof Json.JsonObject)) {
                out[r] = new String[columns.length];
                for (int c = 0; c < columns.length; c++) {
                    out[r][c] = "";
                }
                continue;
            }
            Json.JsonObject row = (Json.JsonObject) rowValue;
            out[r] = new String[columns.length];
            for (int c = 0; c < columns.length; c++) {
                Object cell = row.get(columns[c].trim());
                if (cell == null || cell == Json.NULL) {
                    out[r][c] = "";
                } else if (cell instanceof Double) {
                    double d = (Double) cell;
                    out[r][c] = d == Math.rint(d) && !Double.isInfinite(d)
                            && Math.abs(d) < 1e15
                            ? String.valueOf((long) d)   // 45.0 -> "45"
                            : String.valueOf(d);
                } else {
                    out[r][c] = cell.toString();
                }
            }
        }
        return out;
    }

    // True when the cloud table has this column. Used once per run to see
    // whether the Subak migration (docs/supabase/migration-subak.sql) has
    // been applied: PostgREST answers HTTP 400 for an unknown column, so
    // false means "not there yet". Network trouble still throws, so the
    // caller can retry later instead of deciding on a failed request.
    public boolean hasColumn(String table, String column)
            throws SupabaseUnavailableException {
        HttpRequest request = baseRequest("GET", "/rest/v1/" + table
                + "?select=" + urlEncode(column) + "&limit=1").GET().build();
        try {
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 400) {
                return false;
            }
            if (response.statusCode() >= 400) {
                throw new SupabaseUnavailableException(
                        "Column probe failed: HTTP " + response.statusCode());
            }
            return true;
        } catch (SupabaseUnavailableException e) {
            throw e;
        } catch (IOException e) {
            throw new SupabaseUnavailableException("Supabase unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SupabaseUnavailableException("Supabase call interrupted", e);
        }
    }

    // Uploads photo bytes into the public "photos" bucket, overwriting.
    public void uploadPhoto(String fileName, byte[] bytes)
            throws SupabaseUnavailableException {
        HttpRequest request = baseRequest("POST",
                "/storage/v1/object/photos/" + urlEncode(fileName))
                .header("Content-Type", "application/octet-stream")
                .header("x-upsert", "true")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        send(request);
    }

    // Downloads photo bytes from the bucket; null when the object is missing.
    public byte[] downloadPhoto(String fileName) throws SupabaseUnavailableException {
        HttpRequest request = baseRequest("GET",
                "/storage/v1/object/photos/" + urlEncode(fileName))
                .GET()
                .build();
        try {
            HttpResponse<byte[]> response = http.send(request,
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() >= 400) {
                throw new SupabaseUnavailableException(
                        "Storage download failed: HTTP " + response.statusCode());
            }
            return response.body();
        } catch (SupabaseUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new SupabaseUnavailableException("Storage download error", e);
        }
    }

    // ---------------- HTTP plumbing ----------------

    // One request path for the REST API (JSON in and out).
    private String send(String method, String path, String jsonBody,
            String contentType, String preferHeader, String acceptOverride)
            throws SupabaseUnavailableException {
        HttpRequest.Builder builder = baseRequest(method, path);
        if (jsonBody != null) {
            builder.header("Content-Type", contentType == null
                    ? "application/json" : contentType)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
        } else if ("DELETE".equals(method)) {
            builder.DELETE();
        } else {
            builder.GET();
        }
        if (preferHeader != null) {
            builder.header("Prefer", preferHeader);
        }
        if (acceptOverride != null) {
            builder.header("Accept", acceptOverride);
        }
        return send(builder.build());
    }

    private HttpRequest.Builder baseRequest(String method, String path) {
        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .header("apikey", anonKey)
                .header("Authorization", "Bearer " + anonKey);
    }

    private String send(HttpRequest request) throws SupabaseUnavailableException {
        try {
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new SupabaseUnavailableException("Supabase HTTP "
                        + response.statusCode() + ": "
                        + response.body().substring(0, Math.min(200, response.body().length())));
            }
            return response.body();
        } catch (SupabaseUnavailableException e) {
            throw e;
        } catch (IOException e) {
            throw new SupabaseUnavailableException("Supabase unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SupabaseUnavailableException("Supabase call interrupted", e);
        }
    }

    // URL-encodes the few characters Supabase paths/filters need.
    static String urlEncode(String value) {
        return value.replace("%", "%25").replace(" ", "%20")
                .replace("|", "%7C").replace("#", "%23")
                .replace("?", "%3F").replace("&", "%26");
    }

    // ---------------- JSON helpers (public: SyncManager builds rows) ----------------

    // Escapes a string for a JSON value ("..." around it).
    public static String jsonString(String value) {
        StringBuilder sb = new StringBuilder("\"");
        String v = value == null ? "" : value;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append("\"").toString();
    }

    // A number without quotes; integral values print without a decimal part.
    public static String jsonNumber(double v) {
        if (v == Math.rint(v) && !Double.isInfinite(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    // A whole-row JSON object from alternating key, value pairs; values that
    // are already JSON (from jsonString/jsonNumber) are inserted verbatim.
    public static String jsonObject(String... keyValuePairs) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(jsonString(keyValuePairs[i])).append(":")
                    .append(keyValuePairs[i + 1]);
        }
        return sb.append("}").toString();
    }

    // ==================== minimal JSON parser ====================
    // Recursive descent over exactly the grammar Supabase returns.
    // Values map to: String, Double, Boolean, NULL, JsonObject or
    // JsonArray - the last two are plain arrays plus a count, because
    // java.util collections are not allowed in backend/.
    static final class Json {
        static final Object NULL = new Object() {
            @Override public String toString() { return "null"; }
        };

        // A JSON object: parallel key/value arrays, grown by copying.
        static final class JsonObject {
            private String[] keys = new String[16];
            private Object[] values = new Object[16];
            private int count = 0;

            void put(String key, Object value) {
                for (int k = 0; k < count; k++) {
                    if (keys[k].equals(key)) {
                        values[k] = value;
                        return;
                    }
                }
                if (count == keys.length) {
                    String[] biggerKeys = new String[keys.length * 2];
                    Object[] biggerValues = new Object[values.length * 2];
                    for (int k = 0; k < count; k++) {
                        biggerKeys[k] = keys[k];
                        biggerValues[k] = values[k];
                    }
                    keys = biggerKeys;
                    values = biggerValues;
                }
                keys[count] = key;
                values[count] = value;
                count++;
            }

            // The value for a key, or null when the key is absent.
            Object get(String key) {
                for (int k = 0; k < count; k++) {
                    if (keys[k].equals(key)) {
                        return values[k];
                    }
                }
                return null;
            }

            int size() { return count; }
        }

        // A JSON array: an Object[] grown by copying.
        static final class JsonArray {
            private Object[] items = new Object[16];
            private int count = 0;

            void add(Object value) {
                if (count == items.length) {
                    Object[] bigger = new Object[items.length * 2];
                    for (int k = 0; k < count; k++) {
                        bigger[k] = items[k];
                    }
                    items = bigger;
                }
                items[count++] = value;
            }

            Object get(int index) { return items[index]; }

            int size() { return count; }
        }

        static Object parse(String text) {
            Parser p = new Parser(text);
            Object value = p.parseValue();
            p.skipWhitespace();
            if (!p.atEnd()) {
                throw p.error("trailing characters");
            }
            return value;
        }

        static final class Parser {
            private final String s;
            private int i;

            Parser(String s) { this.s = s; }

            boolean atEnd() { return i >= s.length(); }

            void skipWhitespace() {
                while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
            }

            char peek() {
                if (atEnd()) {
                    throw error("unexpected end of input");
                }
                return s.charAt(i);
            }

            RuntimeException error(String why) {
                return new IllegalArgumentException("JSON error at " + i + ": " + why);
            }

            Object parseValue() {
                skipWhitespace();
                char c = peek();
                switch (c) {
                    case '{': return parseObject();
                    case '[': return parseArray();
                    case '"': return parseString();
                    case 't': expect("true");  return Boolean.TRUE;
                    case 'f': expect("false"); return Boolean.FALSE;
                    case 'n': expect("null");  return NULL;
                    default:   return parseNumber();
                }
            }

            JsonObject parseObject() {
                i++;                                  // '{'
                JsonObject map = new JsonObject();
                skipWhitespace();
                if (peek() == '}') { i++; return map; }
                while (true) {
                    skipWhitespace();
                    String key = parseString();
                    skipWhitespace();
                    if (peek() != ':') {
                        throw error("expected ':'");
                    }
                    i++;
                    map.put(key, parseValue());
                    skipWhitespace();
                    char c = peek();
                    if (c == ',') { i++; continue; }
                    if (c == '}') { i++; return map; }
                    throw error("expected ',' or '}'");
                }
            }

            JsonArray parseArray() {
                i++;                                  // '['
                JsonArray list = new JsonArray();
                skipWhitespace();
                if (peek() == ']') { i++; return list; }
                while (true) {
                    list.add(parseValue());
                    skipWhitespace();
                    char c = peek();
                    if (c == ',') { i++; continue; }
                    if (c == ']') { i++; return list; }
                    throw error("expected ',' or ']'");
                }
            }

            String parseString() {
                if (peek() != '"') {
                    throw error("expected string");
                }
                i++;                                  // opening quote
                StringBuilder sb = new StringBuilder();
                while (true) {
                    if (atEnd()) {
                        throw error("unterminated string");
                    }
                    char c = s.charAt(i++);
                    if (c == '"') {
                        return sb.toString();
                    }
                    if (c == '\\') {
                        char e = peek();
                        i++;
                        switch (e) {
                            case '"':  sb.append('"');  break;
                            case '\\': sb.append('\\'); break;
                            case '/':  sb.append('/');  break;
                            case 'n':  sb.append('\n'); break;
                            case 'r':  sb.append('\r'); break;
                            case 't':  sb.append('\t'); break;
                            case 'b':  sb.append('\b'); break;
                            case 'f':  sb.append('\f'); break;
                            case 'u':
                                if (i + 4 > s.length()) {
                                    throw error("bad \\u escape");
                                }
                                sb.append((char) Integer.parseInt(
                                        s.substring(i, i + 4), 16));
                                i += 4;
                                break;
                            default: throw error("bad escape \\" + e);
                        }
                    } else {
                        sb.append(c);
                    }
                }
            }

            Double parseNumber() {
                int start = i;
                while (!atEnd()) {
                    char c = s.charAt(i);
                    if ((c >= '0' && c <= '9') || c == '-' || c == '+'
                            || c == '.' || c == 'e' || c == 'E') {
                        i++;
                    } else {
                        break;
                    }
                }
                if (i == start) {
                    throw error("unexpected character");
                }
                try {
                    return Double.parseDouble(s.substring(start, i));
                } catch (NumberFormatException e) {
                    throw error("bad number");
                }
            }

            void expect(String word) {
                if (!s.startsWith(word, i)) {
                    throw error("expected " + word);
                }
                i += word.length();
            }
        }
    }
}
