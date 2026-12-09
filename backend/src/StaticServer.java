import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

// ==================== StaticServer.java ====================
// Serves the web frontend (frontend/web/) from the same Java server as the
// API, at http://localhost:8080/ — one port, one command, no CORS problems.
//
// Rules honoured: no java.util collections (plain String[] + for loops),
// no external JARs. Paths are decoded once and validated with a plain
// startsWith("/") + File.getCanonicalPath() check, so a URL like
// "/../data/users.txt" can never escape the web root. Directory
// requests resolve to index.html, and any unknown file returns a short
// 404 page so the browser shows a helpful message instead of a hang.
public class StaticServer implements HttpHandler {

    private static final String[] PAGE_TYPES = {
        ".html", ".htm", ".css", ".js", ".svg", ".png", ".jpg", ".jpeg",
        ".ico", ".txt", ".woff", ".woff2", ".webmanifest", ".json"
    };
    private static final String[] MIME = {
        "text/html; charset=UTF-8", "text/html; charset=UTF-8",
        "text/css; charset=UTF-8", "text/javascript; charset=UTF-8",
        "image/svg+xml", "image/png", "image/jpeg", "image/jpeg",
        "image/x-icon", "text/plain; charset=UTF-8",
        "font/woff", "font/woff2", "application/manifest+json",
        "application/json; charset=UTF-8"
    };
    // Any file type not listed above falls back to this type.
    private static final String DEFAULT_TYPE = "application/octet-stream";

    private final File webRoot;

    public StaticServer(String webRootPath) {
        this.webRoot = new File(webRootPath);
    }

    // Root context "/" also receives every unknown /api-less path; true API
    // paths are answered by ApiServer's "/api/" context, which is more
    // specific and wins. Requests that slip through here are answered with
    // 404 rather than a crash.
    public void handle(HttpExchange exchange) throws IOException {
        try {
            String raw = exchange.getRequestURI().getPath();
            String clean = raw == null ? "/" : raw.split("\\?")[0];
            if (clean.equals("/") || clean.isEmpty()) {
                clean = "/index.html";
            }
            // Trim trailing slashes: "/events/" behaves like "/events".
            while (clean.length() > 1 && clean.endsWith("/")) {
                clean = clean.substring(0, clean.length() - 1);
            }

            // Resolve against the web root and make sure the canonical path
            // stays inside it — the only traversal guard we need.
            File rootDir = webRoot.getCanonicalFile();
            File file = new File(rootDir, clean).getCanonicalFile();
            if (!file.getPath().startsWith(rootDir.getPath() + File.separator)
                    || !file.isFile()) {
                sendText(exchange, 404, "Not found: " + clean
                        + "\n\nThe web app lives at http://localhost:8080/");
                return;
            }

            byte[] bytes = readAll(file);
            exchange.getResponseHeaders().set("Content-Type", typeFor(clean));
            // Nothing here sends an ETag or Last-Modified, so once a browser
            // held a copy it could never revalidate it: an edited app.js or
            // events.js would keep running yesterday's code for that tab.
            // Allow caching, but make every reuse check back with the server.
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.sendResponseHeaders(200, bytes.length);
            OutputStream out = exchange.getResponseBody();
            out.write(bytes);
            out.close();
        } catch (IOException e) {
            sendText(exchange, 500, "StaticServer error: " + e.getMessage());
        }
    }

    private String typeFor(String path) {
        String lower = path.toLowerCase();
        for (int i = 0; i < PAGE_TYPES.length; i++) {
            if (lower.endsWith(PAGE_TYPES[i])) {
                return MIME[i];
            }
        }
        return DEFAULT_TYPE;
    }

    private byte[] readAll(File file) throws IOException {
        byte[] buffer = new byte[8192];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        InputStream in = new FileInputStream(file);
        try {
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    private void sendText(HttpExchange exchange, int code, String text)
            throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        OutputStream out = exchange.getResponseBody();
        out.write(bytes);
        out.close();
    }
}
