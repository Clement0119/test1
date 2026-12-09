import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

import exceptions.AIServiceException;
import exceptions.DuplicateJoinException;
import exceptions.EventClosedException;
import exceptions.EventFullException;
import exceptions.InvalidTrashInputException;
import exceptions.MissingEvidenceException;
import exceptions.UnauthorizedAccessException;
import exceptions.UnverifiedEvidenceException;

// ==================== ApiServer.java ====================
// Written by Member 3 (AI, HTTP Bridge, CLI).
// The "front door" between the web app and the Java backend.
// Uses Java's built-in com.sun.net.httpserver.HttpServer (no external JARs)
// on http://localhost:8080. Every endpoint is listed in API_CONTRACT.md.
//
// Authentication (public-auth hardening): /api/login takes a password and
// returns a 24-hour session token; every state-changing endpoint resolves
// the caller from token=, EXCEPT that the legacy bare userId= is still
// honoured while the server is bound to localhost (ConsoleMenu, SmokeTest
// and local demos). Token failures return ERROR|UnauthorizedAccessException.
//
// Response formats (plain text, UTF-8):
//   OK|field1|field2...                single-line success
//   line1\nline2...  or  EMPTY         list endpoints
//   ERROR|<ExceptionName>|<message>    rule broken / bad input
//   FALLBACK|<offline advice>          AI unavailable (AIServiceException)
//
// No Java Collections are used: query parameters are found with a plain
// for loop over a String[] produced by split().
public class ApiServer {
    public static final int PORT = 8080;

    // SERVER_HOST in config.txt decides who can reach the app:
    //   absent / "localhost"  -> this machine only (the default demo setup)
    //   "0.0.0.0"             -> every device on the LAN, e.g. phones on the
    //                            same Wi-Fi opening http://<this-pc-ip>:8080/
    // A missing or unreadable config.txt keeps the safe default.
    private static final String CONFIG_FILE = "config.txt";
    private static final String DEFAULT_HOST = "localhost";

    private BaliEcoManager manager;
    private AIHelper aiHelper;
    private HttpServer server;

    // Set in start(): true when the server is bound to localhost (the
    // default demo setup). While true, state-changing endpoints still accept
    // the legacy bare userId= (ConsoleMenu-era clients, SmokeTest, local
    // demos). On any other bind (0.0.0.0 = LAN/public) the bypass is OFF and
    // every state-changing call must carry a valid token=.
    private boolean localhostOnly = true;

    // Every token-auth failure (missing, invalid or expired token) replies
    // with this same message, so an attacker cannot probe token validity.
    private static final String SESSION_REQUIRED =
            "Session expired or not logged in - please login again";

    public ApiServer(BaliEcoManager manager, AIHelper aiHelper) {
        this.manager = manager;
        this.aiHelper = aiHelper;
    }

    // Optional cloud sync layer: set by Main after SyncManager.attach();
    // null keeps /api/syncStatus reporting DISABLED (purely file-based).
    private SyncManager sync;

    public void setSyncManager(SyncManager sync) {
        this.sync = sync;
    }

    // Opens port 8080 and starts listening. Returns immediately; the server
    // keeps running on its own background thread.
    public void start() throws IOException {
        String host = readHostConfig();
        localhostOnly = host.equals(DEFAULT_HOST);
        server = HttpServer.create(new InetSocketAddress(host, PORT), 0);
        server.createContext("/api/", new ApiHandler());
        // The web frontend lives in frontend/web/ and is served at "/" so the
        // whole app runs from one port: http://localhost:8080/  ("/api/" is
        // more specific, so endpoints are unaffected).
        server.createContext("/", new StaticServer("frontend/web"));
        // 4 worker threads: a slow /api/askAI call (up to ~38 s) must not
        // freeze the other GUI buttons. The plain arrays stay safe because
        // every non-AI request locks the manager (see ApiHandler.handle).
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("[ApiServer] Running at http://" + host + ":" + PORT + "/api/");
        System.out.println("[ApiServer] Web app served at http://" + host + ":" + PORT + "/");
        if (!host.equals(DEFAULT_HOST)) {
            System.out.println("[ApiServer] Other devices on the network can open the app");
            System.out.println("[ApiServer] at this machine's IP, port " + PORT + ".");
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            System.out.println("[ApiServer] Stopped.");
        }
    }

    // Reads SERVER_HOST from config.txt. Any problem (file missing, key
    // absent, blank value, read error) falls back to the safe default so a
    // missing config can never accidentally expose the app to the network.
    private String readHostConfig() {
        BufferedReader reader = null;
        try {
            File file = new File(CONFIG_FILE);
            if (!file.exists()) { return DEFAULT_HOST; }
            reader = new BufferedReader(new FileReader(file));
            String line = reader.readLine();
            while (line != null) {
                line = line.trim();
                if (line.startsWith("SERVER_HOST=")) {
                    String value = line.substring("SERVER_HOST=".length()).trim();
                    return value.isEmpty() ? DEFAULT_HOST : value;
                }
                line = reader.readLine();
            }
            return DEFAULT_HOST;
        } catch (Exception e) {
            return DEFAULT_HOST;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) { }
            }
        }
    }

    // ---------------------------------------------------------------
    // Single handler for every /api/... path. It reads the path, picks
    // the matching method with an if/else chain, and always replies.
    // ---------------------------------------------------------------
    private class ApiHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            // /api/photo can answer with raw image bytes, so it bypasses the
            // text-only reply path below.
            if (path.equals("/api/photo")) {
                try {
                    handlePhoto(exchange, query);
                } catch (Exception e) {
                    sendText(exchange, error("ServerError",
                            e.getClass().getSimpleName() + ": " + e.getMessage()));
                }
                return;
            }
            String response;
            try {
                if (path.equals("/api/askAI")) {
                    // The AI call can take seconds and does not touch the
                    // arrays, so it runs WITHOUT locking the manager and
                    // other requests are served by the other worker threads.
                    response = askAI(query);
                } else if (path.equals("/api/verifyPhoto")) {
                    // Same reason: the vision call is slow, so the manager is
                    // locked only for the two short lookups inside.
                    response = verifyPhoto(query);
                } else if (path.equals("/api/describePhoto")) {
                    // Also a slow vision call: same locking as verifyPhoto.
                    response = describePhoto(query);
                } else {
                    // ConsoleMenu runs on the main thread and uses the same
                    // manager, so both sides lock it before touching the arrays.
                    synchronized (manager) {
                        response = route(path, query);
                    }
                }
            } catch (IllegalArgumentException e) {
                // URLDecoder throws this for broken %-escapes like "%zz"
                response = error("InvalidInput", "Badly encoded request parameter");
            } catch (Exception e) {
                // Last safety net: the server must NEVER crash.
                response = error("ServerError", e.getClass().getSimpleName()
                        + ": " + e.getMessage());
            }
            System.out.println("[ApiServer] " + path + " -> " + firstLine(response));
            sendText(exchange, response);
        }
    }

    // Maps each endpoint path to its handler method.
    private String route(String path, String query) {
        if (path.equals("/api/login"))        return login(query);
        if (path.equals("/api/register"))     return register(query);
        if (path.equals("/api/me"))           return me(query);
        if (path.equals("/api/leaderboard"))  return listOrEmpty(manager.getLeaderboard());
        if (path.equals("/api/spots"))        return listOrEmpty(manager.getAllSpotsText());
        if (path.equals("/api/addBin"))       return addBin(query);
        if (path.equals("/api/reportDirty"))  return reportDirty(query);
        if (path.equals("/api/cleanSpot"))    return cleanSpot(query);
        if (path.equals("/api/events"))       return listOrEmpty(manager.getEventsText());
        if (path.equals("/api/createEvent"))  return createEvent(query);
        if (path.equals("/api/joinEvent"))    return joinEvent(query);
        if (path.equals("/api/logTrash"))     return logTrash(query);
        if (path.equals("/api/pendingCount")) return pendingCount();
        if (path.equals("/api/report"))       return report(query);
        if (path.equals("/api/logout"))       return logout(query);
        if (path.equals("/api/setEventPoints")) return setEventPoints(query);
        if (path.equals("/api/completeEvent")) return completeEvent(query);
        if (path.equals("/api/tiers"))        return listOrEmpty(manager.getTiersText());
        if (path.equals("/api/setAvatar"))    return setAvatar(query);
        if (path.equals("/api/setEventPoster")) return setEventPoster(query);
        if (path.equals("/api/favoriteEvent")) return favoriteEvent(query);
        if (path.equals("/api/favorites"))    return favorites(query);
        if (path.equals("/api/syncStatus"))   return syncStatus();
        if (path.equals("/api/supabaseConfig")) return supabaseConfig();
        return error("NotFound", "Unknown endpoint " + path);
    }

    // ======================= cloud sync status =======================

    // GET /api/syncStatus -> OK|ONLINE | OK|OFFLINE|<pending> | OK|DISABLED
    // Lets the web app show the offline banner and queue size.
    private String syncStatus() {
        if (sync == null) {
            return "OK|DISABLED";
        }
        if (sync.isOnline()) {
            return "OK|ONLINE";
        }
        return "OK|OFFLINE|" + sync.pendingCount();
    }

    // GET /api/supabaseConfig -> OK|url|anonKey, or ERROR|Disabled when the
    // sync layer is off. The web frontend uses the pair to subscribe to
    // Supabase realtime; the anon key is public by design (the data has no
    // secrets and this app holds no service_role key anywhere).
    private String supabaseConfig() {
        SupabaseConfig config = SupabaseConfig.load();
        if (!config.enabled()) {
            return error("Disabled", "Supabase sync is not configured");
        }
        return "OK|" + config.url() + "|" + config.anonKey();
    }

    // ======================= auth resolution =======================

    // Resolves who is making a state-changing call: a valid token wins;
    // otherwise a bare userId= is honoured ONLY while bound to localhost
    // (ConsoleMenu, SmokeTest, local demos). Returns the userId, or null
    // when the caller must be rejected with ERROR|UnauthorizedAccessException.
    private String resolveUser(String query) {
        String token = param(query, "token");
        if (!token.isEmpty()) {
            String userId = manager.resolveSession(token);
            if (userId != null) {
                return userId;
            }
            return null;
        }
        if (localhostOnly) {
            String userId = id(query, "userId");
            if (!userId.isEmpty() && manager.findUserById(userId) != null) {
                return userId;
            }
        }
        return null;
    }

    // ======================= endpoint methods =======================

    // GET /api/login?userId=U001&password=...
    // Verifies the password (authenticate) and issues a 24-hour session
    // token. The reply gains one trailing field: the token.
    // A legacy account (no stored password yet) silently stores the offered
    // password on this first successful login - self-service migration.
    private String login(String query) {
        String userId = id(query, "userId");
        if (userId.isEmpty()) {
            return error("NotFound", "User not found");
        }
        String password = param(query, "password");
        User user = manager.authenticate(userId, password);
        if (user == null) {
            // Unknown ID and wrong password answer identically so an
            // attacker cannot probe which IDs exist.
            return error("InvalidInput", "Invalid user ID or password");
        }
        String token = manager.createSession(user.getUserId());
        if (token == null) {
            return error("ServerError", "Could not create a session");
        }
        return profileReply(user, token);
    }

    // The profile line shared by login and me:
    // OK|ROLE|UserID|Name|Points|Level|Badge|Token|TierNumber|TierName|Avatar
    //   |StreakDays|Multiplier|LitToday
    private String profileReply(User user, String token) {
        return "OK|" + user.getRole() + "|" + user.getUserId() + "|" + user.getName()
                + "|" + user.getPoints() + "|" + user.getLevel() + "|" + user.getBadgeName()
                + "|" + token + "|" + user.getTierNumber() + "|" + user.getTierName()
                + "|" + user.getAvatarPhoto() + "|" + manager.getStreakText(user);
    }

    // GET /api/me?token=...  -> the same profile line as login, for the
    // signed-in user (re-reads points, tier and streak without a password,
    // e.g. after "remember me" restored the session).
    private String me(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        User user = manager.findUserById(userId);
        if (user == null) {
            return error("NotFound", "User not found");
        }
        return profileReply(user, param(query, "token"));
    }

    // GET /api/setAvatar?token=...&photo=U001_1732000123.jpg  -> OK|Avatar updated
    // photo= blank clears the picture. The photo must have been uploaded by
    // the same user through POST /api/photo first.
    private String setAvatar(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        String photo = param(query, "photo");
        if (!manager.setUserAvatar(userId, photo)) {
            return error("InvalidInput", "That photo is not one of your uploads");
        }
        return photo.isEmpty() ? "OK|Avatar removed" : "OK|Avatar updated";
    }

    // GET /api/setEventPoster?token=...&eventId=E001&photo=U002_1732000123.jpg
    // -> OK|Poster updated. photo= blank removes the poster. Only the
    // event's organizer may, with a photo they uploaded via POST /api/photo.
    private String setEventPoster(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        String photo = param(query, "photo");
        try {
            String problem = manager.setEventPoster(userId, id(query, "eventId"), photo);
            if (problem != null) {
                return error(problem.startsWith("Event") ? "NotFound" : "InvalidInput", problem);
            }
            return photo.isEmpty() ? "OK|Poster removed" : "OK|Poster updated";
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        }
    }

    // GET /api/favoriteEvent?token=...&eventId=E001&on=true  -> OK|ADDED
    // on=false removes it -> OK|REMOVED. Saved in data/favorites.txt.
    private String favoriteEvent(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        boolean on = !"false".equalsIgnoreCase(param(query, "on"));
        String result = manager.setFavorite(userId, id(query, "eventId"), on);
        if (result == null) {
            return error("NotFound", "Event not found");
        }
        return "OK|" + result;
    }

    // GET /api/favorites?token=...  -> OK|E001,E003  (OK|NONE when none)
    private String favorites(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        return "OK|" + manager.getFavoritesCsv(userId);
    }

    // POST /api/logout?token=...  -> OK|Logged out
    // Revokes one session. An unknown token also replies OK: logging out
    // twice, or after a restart, is never an error worth showing a user.
    private String logout(String query) {
        manager.invalidateSession(param(query, "token"));
        return "OK|Logged out";
    }

    // GET /api/register?name=...&role=LOCAL&password=...
    // The password minimum (6 characters) is enforced here so the client
    // gets a specific error message, not just "registration failed".
    private String register(String query) {
        String name = param(query, "name");
        String role = param(query, "role").toUpperCase();
        String password = param(query, "password");
        if (name.isEmpty()) {
            return error("InvalidInput", "Name is required");
        }
        if (!isValidRole(role)) {
            return error("InvalidInput", "Invalid role");
        }
        if (password.length() < 6) {
            return error("InvalidInput", "Password must be at least 6 characters");
        }
        User user = manager.registerUser(name, role, password);
        if (user == null) {
            return error("InvalidInput", "Invalid role");
        }
        return "OK|" + user.getUserId() + "|Registered successfully";
    }

    // GET /api/addBin?token=...&area=...&desc=...&bins=...
    private String addBin(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        String area = param(query, "area");
        String desc = param(query, "desc");
        if (area.isEmpty() || desc.isEmpty()) {
            return error("InvalidInput", "Area and description required");
        }
        try {
            BinSpot spot = manager.addBinSpot(userId, area, desc,
                    param(query, "bins"), coord(query, "lat"), coord(query, "lng"));
            return "OK|" + spot.getSpotId() + "|Bin spot added";
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        }
    }

    // GET /api/reportDirty?token=...&area=...&desc=...
    private String reportDirty(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        String area = param(query, "area");
        String desc = param(query, "desc");
        // Check each reason separately: the manager returns null for BOTH
        // blank input and an unknown user, so we tell them apart here.
        if (area.isEmpty() || desc.isEmpty()) {
            return error("InvalidInput", "Area and description required");
        }
        if (manager.findUserById(userId) == null) {
            return error("NotFound", "User not found");
        }
        String photo = param(query, "photo");
        // An explicit "clean" verdict from the vision model blocks the report
        // here, not only in the GUI: the rule is the server's.
        try {
            manager.checkEvidence(photo);
        } catch (UnverifiedEvidenceException e) {
            return error("UnverifiedEvidenceException", e.getMessage());
        }
        DirtySpot spot = manager.reportDirtySpot(userId, area, desc,
                photo, coord(query, "lat"), coord(query, "lng"));
        if (spot == null) {
            return error("InvalidInput", "Area and description required");
        }
        return "OK|" + spot.getSpotId() + "|Dirty spot reported";
    }

    // GET /api/cleanSpot?token=...&spotId=...&photo=...
    private String cleanSpot(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        try {
            String result = manager.verifyDirtySpot(userId,
                    id(query, "spotId"), param(query, "photo"));
            if (result == null) {
                return error("NotFound", "Dirty spot not found");
            }
            return "OK|" + result;
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        } catch (MissingEvidenceException e) {
            return error("MissingEvidenceException", e.getMessage());
        }
    }

    // GET /api/createEvent?token=...&title=...&category=...&date=...&maxCap=20[&poster=U002_123.jpg]
    private String createEvent(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        int maxCap;
        try {
            maxCap = Integer.parseInt(param(query, "maxCap"));
        } catch (NumberFormatException e) {
            return error("InvalidInput", "Max capacity must be a whole number");
        }
        // Upper limit stops a huge number from creating a giant participant array.
        if (maxCap < 1 || maxCap > 500) {
            return error("InvalidInput", "Max capacity must be between 1 and 500");
        }
        // Optional reward points (Subak): blank means 0.
        int points = eventPoints(query);
        if (points < 0) {
            return error("InvalidInput", POINTS_RANGE);
        }
        try {
            CleanupEvent event = manager.createEvent(userId,
                    param(query, "title"), param(query, "category"),
                    param(query, "date"), maxCap,
                    coord(query, "lat"), coord(query, "lng"), points,
                    param(query, "poster"));
            if (event == null) {
                return error("InvalidInput", param(query, "poster").isEmpty()
                        ? "Title, category and date are required"
                        : "Title, category and date are required, and the poster must be your own upload");
            }
            return "OK|" + event.getEventId() + "|Event created";
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        }
    }

    // GET /api/joinEvent?token=...&eventId=...
    private String joinEvent(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        try {
            String result = manager.joinEvent(userId, id(query, "eventId"));
            if (result == null) {
                return error("NotFound", "User or event not found");
            }
            return "OK|" + result;
        } catch (DuplicateJoinException e) {
            return error("DuplicateJoinException", e.getMessage());
        } catch (EventFullException e) {
            return error("EventFullException", e.getMessage());
        } catch (EventClosedException e) {
            return error("EventClosedException", e.getMessage());
        }
    }

    // ---------- Subak: organizer reward controls and tiers ----------

    private static final String POINTS_RANGE =
            "Event points must be a whole number from 0 to " + BaliEcoManager.MAX_EVENT_POINTS;

    // Reads the optional points= parameter: blank -> 0, bad or out of
    // range -> -1 (the caller answers with POINTS_RANGE).
    private int eventPoints(String query) {
        String text = param(query, "points");
        if (text.isEmpty()) {
            return 0;
        }
        try {
            int value = Integer.parseInt(text);
            return value >= 0 && value <= BaliEcoManager.MAX_EVENT_POINTS ? value : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // GET /api/setEventPoints?token=...&eventId=...&points=40
    private String setEventPoints(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        if (param(query, "points").isEmpty()) {
            return error("InvalidInput", POINTS_RANGE);
        }
        int points = eventPoints(query);
        if (points < 0) {
            return error("InvalidInput", POINTS_RANGE);
        }
        try {
            String result = manager.setEventPoints(userId, id(query, "eventId"), points);
            if (result == null) {
                return error("NotFound", "User or event not found");
            }
            return "OK|" + result;
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        } catch (EventClosedException e) {
            return error("EventClosedException", e.getMessage());
        }
    }

    // GET /api/completeEvent?token=...&eventId=...  ->  OK|Event completed|paid|points
    private String completeEvent(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        try {
            String result = manager.completeEvent(userId, id(query, "eventId"));
            if (result == null) {
                return error("NotFound", "User or event not found");
            }
            return "OK|Event completed|" + result;
        } catch (UnauthorizedAccessException e) {
            return error("UnauthorizedAccessException", e.getMessage());
        } catch (EventClosedException e) {
            return error("EventClosedException", e.getMessage());
        }
    }

    // GET /api/logTrash?token=...&eventId=...&type=Plastic&weight=4.5
    private String logTrash(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        double weight;
        try {
            weight = Double.parseDouble(param(query, "weight"));
        } catch (NumberFormatException e) {
            return error("InvalidTrashInputException", "Weight must be a number");
        }
        // NaN / Infinity would slip past the manager's range check.
        if (Double.isNaN(weight) || Double.isInfinite(weight)) {
            return error("InvalidTrashInputException", "Weight must be > 0 and <= 500 kg");
        }
        String eventId = id(query, "eventId");
        if (eventId.isEmpty()) {
            eventId = "NONE";   // trash collected outside an event
        }
        try {
            String result = manager.logTrash(userId, eventId,
                    param(query, "type"), weight);
            if (result == null) {
                return error("NotFound", "User not found");
            }
            return "OK|" + result;   // OK|45|Level 2|Beach Guardian|3|3 (streak, multiplier)
        } catch (InvalidTrashInputException e) {
            return error("InvalidTrashInputException", e.getMessage());
        }
    }

    // GET /api/pendingCount  -> OK|3
    // Number of PENDING dirty spots, for the Government Employee alert banner.
    private String pendingCount() {
        int pending = 0;
        for (int i = 0; i < manager.getSpotCount(); i++) {
            BaliSpot spot = manager.getSpotAt(i);
            if (spot instanceof DirtySpot
                    && "PENDING".equals(((DirtySpot) spot).getStatus())) {
                pending++;
            }
        }
        return "OK|" + pending;
    }

    // GET /api/report?token=...  (Event Organizers only)
    // Writes data/cleanup_report.txt and returns each report line as a field:
    //   OK|Total trash collected: 24.5 kg|Cleaned spots: 1|Top volunteer: ...
    private String report(String query) {
        String userId = resolveUser(query);
        if (userId == null) {
            return error("UnauthorizedAccessException", SESSION_REQUIRED);
        }
        User user = manager.findUserById(userId);
        if (user == null || !user.getRole().equals("ORGANIZER")) {
            return error("UnauthorizedAccessException",
                    "Only Event Organizers can generate impact reports");
        }
        String text = manager.generateSummaryReport();
        return "OK|" + text.replace("|", "/").replace("\r", "").replace("\n", "|");
    }

    // GET /api/askAI?item=oily+banana+leaf
    private String askAI(String query) {
        String item = param(query, "item");
        if (item.isEmpty()) {
            return error("InvalidInput", "Please type a waste item to ask about");
        }
        try {
            String reply = aiHelper.ask(item, languageName(param(query, "lang")));
            // A '|' inside the reply would break the client's split, so swap it out.
            return "OK|" + reply.replace("|", "/");
        } catch (AIServiceException e) {
            System.out.println("[ApiServer] AI offline: " + e.getMessage());
            return "FALLBACK|" + AIHelper.FALLBACK_MESSAGE;
        }
    }

    // GET /api/verifyPhoto?token=...&name=S002_1732000123.jpg
    // -> OK|rubbish|plastic bottles on the sand
    //    OK|clean|empty footpath
    //    OK|unsure|too dark
    //    FALLBACK|<advice>   (AI offline - the report is still accepted)
    // The verdict is remembered against the photo name so /api/reportDirty
    // can enforce it. Token/user resolution happens inside the short
    // synchronized block because this handler runs without the manager
    // lock while the (slow) vision call is in flight.
    private String verifyPhoto(String query) {
        String name = param(query, "name");
        byte[] bytes;
        synchronized (manager) {
            String userId = resolveUser(query);
            if (userId == null) {
                return error("UnauthorizedAccessException", SESSION_REQUIRED);
            }
            bytes = manager.readSpotPhoto(name);
        }
        if (bytes == null) {
            return error("NotFound", "No such photo");
        }
        try {
            String verdict = aiHelper.checkPhoto(bytes, name);
            synchronized (manager) {
                manager.recordPhotoVerdict(name, verdict);
            }
            System.out.println("[ApiServer] /api/verifyPhoto " + name + " -> " + verdict);
            return "OK|" + verdict;
        } catch (AIServiceException e) {
            System.out.println("[ApiServer] Photo check offline: " + e.getMessage());
            return "FALLBACK|" + AIHelper.FALLBACK_MESSAGE;
        }
    }

    // GET /api/describePhoto?token=...&name=U001_1732000123.jpg[&lang=ms]
    // -> OK|<one or two sentences describing the litter in the photo>
    //    FALLBACK|<advice>   (AI offline - the user types the description)
    // Used by the report form to pre-fill "What you saw". The location is
    // never asked of the AI: the user already picked it on the map.
    private String describePhoto(String query) {
        String name = param(query, "name");
        byte[] bytes;
        synchronized (manager) {
            String userId = resolveUser(query);
            if (userId == null) {
                return error("UnauthorizedAccessException", SESSION_REQUIRED);
            }
            bytes = manager.readSpotPhoto(name);
        }
        if (bytes == null) {
            return error("NotFound", "No such photo");
        }
        try {
            String text = aiHelper.describePhoto(bytes, name,
                    languageName(param(query, "lang")));
            return "OK|" + text.replace("|", "/");
        } catch (AIServiceException e) {
            System.out.println("[ApiServer] Photo description offline: " + e.getMessage());
            return "FALLBACK|The AI could not describe this photo right now. "
                    + "Please describe what you saw in a few words.";
        }
    }

    // The web app's interface language code -> the language name put into
    // AI prompts. Unknown or blank codes mean English.
    private String languageName(String code) {
        String c = code == null ? "" : code.trim().toLowerCase();
        if (c.equals("ms")) return "Bahasa Melayu (Malay)";
        if (c.equals("zh")) return "Simplified Chinese";
        if (c.equals("ta")) return "Tamil";
        return "";
    }

    // ======================= photo endpoints =======================

    // GET  /api/photo?name=S002_1732000123.jpg  -> raw jpg/png bytes
    // POST /api/photo?token=...                 -> body is the image
    private void handlePhoto(HttpExchange exchange, String query) throws IOException {
        if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            synchronized (manager) {
                String userId = resolveUser(query);
                if (userId == null) {
                    sendText(exchange, error("UnauthorizedAccessException", SESSION_REQUIRED));
                    return;
                }
            }
            byte[] bytes = readBody(exchange);
            if (bytes == null) {
                sendText(exchange, error("InvalidInput", "Photo too large"));
                return;
            }
            String name = manager.storeSpotPhoto(bytes, resolvedPhotoUserId(query));
            if (name == null) {
                sendText(exchange, error("InvalidInput",
                        "Unsupported photo format (jpg or png only)"));
                return;
            }
            System.out.println("[ApiServer] /api/photo POST -> OK|" + name);
            sendText(exchange, "OK|" + name);
            return;
        }

        String name = param(query, "name");
        byte[] bytes = manager.readSpotPhoto(name);
        if (bytes == null) {
            sendText(exchange, error("NotFound", "No such photo"));
            return;
        }
        System.out.println("[ApiServer] /api/photo GET -> " + name
                + " (" + bytes.length + " bytes)");
        sendBytes(exchange, bytes, contentTypeFor(name));
    }

    private String contentTypeFor(String name) {
        String lower = name == null ? "" : name.toLowerCase();
        return lower.endsWith(".png") ? "image/png" : "image/jpeg";
    }

    // The uploaded photo's stored file name is prefixed with the uploader's
    // ID; this resolves it AFTER the auth check above passed (the resolve
    // call must sit inside a manager lock, which the auth block provides).
    private String resolvedPhotoUserId(String query) {
        String token = param(query, "token");
        if (!token.isEmpty()) {
            String byToken = manager.resolveSession(token);
            if (byToken != null) {
                return byToken;
            }
        }
        return localhostOnly ? id(query, "userId") : "";
    }

    // Reads the POST body into a plain byte[], refusing anything larger than
    // the 5 MB photo limit. No java.util collections are used.
    private byte[] readBody(HttpExchange exchange) throws IOException {
        byte[] buffer = new byte[8192];
        byte[] data = new byte[0];
        int total = 0;
        int read;
        InputStream in = exchange.getRequestBody();
        while ((read = in.read(buffer)) != -1) {
            if (total + read > FileManager.MAX_PHOTO_BYTES) {
                return null;
            }
            byte[] grown = new byte[total + read];
            for (int i = 0; i < total; i++) {
                grown[i] = data[i];
            }
            for (int i = 0; i < read; i++) {
                grown[total + i] = buffer[i];
            }
            data = grown;
            total += read;
        }
        return data;
    }

    private void sendBytes(HttpExchange exchange, byte[] bytes, String contentType)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream out = exchange.getResponseBody();
        out.write(bytes);
        out.close();
    }

    // ======================= helper methods =======================

    // Finds one query parameter by name and URL-decodes it.
    // Returns "" (never null) when it is missing, so callers can use isEmpty().
    // '|' and line breaks are replaced because they would corrupt the
    // pipe-delimited .txt files and the pipe-delimited replies.
    private String param(String query, String name) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        String[] pairs = query.split("&");
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            String key = eq >= 0 ? pairs[i].substring(0, eq) : pairs[i];
            if (key.equals(name)) {
                String raw = eq >= 0 ? pairs[i].substring(eq + 1) : "";
                String value = URLDecoder.decode(raw, StandardCharsets.UTF_8);
                value = value.replace("|", "/").replace("\r", " ").replace("\n", " ");
                return value.trim();
            }
        }
        return "";
    }

    // IDs (U001, S002, E001) are always upper case, so "u001" typed in the
    // GUI still matches - same behaviour as the console menu.
    private String id(String query, String name) {
        return param(query, name).toUpperCase();
    }

    // Latitude/longitude are optional: a missing or broken value becomes 0,0
    // (unknown) so a bad GPS reading never fails a whole report.
    private double coord(String query, String name) {
        String text = param(query, name);
        if (text.isEmpty()) {
            return 0.0;
        }
        try {
            double value = Double.parseDouble(text);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return 0.0;
            }
            return value;
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private boolean isValidRole(String role) {
        return role.equals("LOCAL") || role.equals("TOURIST")
                || role.equals("ORGANIZER") || role.equals("GOV");
    }

    // The manager returns "" for an empty list; the contract wants "EMPTY".
    private String listOrEmpty(String lines) {
        if (lines == null || lines.isEmpty()) {
            return "EMPTY";
        }
        return lines;
    }

    private String error(String name, String message) {
        String safe = message == null ? "Unknown error" : message.replace("|", "/");
        return "ERROR|" + name + "|" + safe;
    }

    private String firstLine(String text) {
        int nl = text.indexOf('\n');
        return nl >= 0 ? text.substring(0, nl) + " ..." : text;
    }

    // Writes the reply as UTF-8 plain text with HTTP 200. The web client
    // reads the body and decides success/failure from the OK| / ERROR| / FALLBACK| prefix.
    private void sendText(HttpExchange exchange, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream out = exchange.getResponseBody();
        out.write(bytes);
        out.close();
    }
}
