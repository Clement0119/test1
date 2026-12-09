import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

// Pipe-delimited .txt persistence for data/, written by Member 2.
// All parsing uses split("\\|", -1) so trailing empty fields (e.g. a
// pending dirty spot with no photo, or an event with no participants)
// never crash a reload. Uses Member 1's model toFileString() writers.
// Saves are atomic (write to .tmp, then rename over the target) and are
// verified with checkError(), so a failed save can never pass silently.
public class FileManager {
    private static final String DATA_DIR = "data";

    private static final String PHOTO_DIR = "photos";
    public static final long MAX_PHOTO_BYTES = 5L * 1024L * 1024L;

    public FileManager() {
        File dir = new File(DATA_DIR);
        if (!dir.exists() && !dir.mkdir()) {
            System.err.println("WARNING: could not create " + DATA_DIR
                    + "/ - saves will fail until it exists.");
        }
        File photos = new File(DATA_DIR, PHOTO_DIR);
        if (!photos.exists() && !photos.mkdir()) {
            System.err.println("WARNING: could not create " + DATA_DIR + "/"
                    + PHOTO_DIR + " - photo uploads will fail until it exists.");
        }
    }

    // ---------------- proof photo store (data/photos/) ----------------
    // Photos are saved under a generated file name and served by
    // /api/photo, so every user can see the evidence even though the
    // file lives on the machine that runs the Java backend.

    public File getPhotoDir() {
        return new File(DATA_DIR, PHOTO_DIR);
    }

    // Returns the stored file name (e.g. "S002_1732000123.jpg") or null
    // when the bytes are empty, too large, or not a real jpg/png.
    public String storePhoto(byte[] bytes, String spotId) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_PHOTO_BYTES) {
            return null;
        }
        String extension = photoExtension(bytes);
        if (extension == null) {
            return null;
        }
        String safeId = sanitisePhotoPart(spotId);
        String name = safeId + "_" + System.currentTimeMillis() + "." + extension;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(new File(getPhotoDir(), name));
            out.write(bytes);
            out.flush();
            return name;
        } catch (Exception e) {
            System.err.println("WARNING: could not store photo " + name
                    + " - " + e.getMessage());
            return null;
        } finally {
            if (out != null) {
                try { out.close(); } catch (Exception ignored) { }
            }
        }
    }

    public boolean hasPhoto(String fileName) {
        return readPhoto(fileName) != null;
    }

    // Caches a cloud-downloaded photo under its own (already safe) name.
    // Best effort: a failure just means the next read goes to the cloud
    // again. Only safe names are written, same rule as readPhoto.
    public void writePhotoBytes(String fileName, byte[] bytes) {
        if (!isSafePhotoName(fileName) || bytes == null || bytes.length == 0
                || bytes.length > MAX_PHOTO_BYTES) {
            return;
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(new File(getPhotoDir(), fileName));
            out.write(bytes);
            out.flush();
        } catch (Exception e) {
            System.err.println("WARNING: could not cache cloud photo " + fileName
                    + " - " + e.getMessage());
        } finally {
            if (out != null) {
                try { out.close(); } catch (Exception ignored) { }
            }
        }
    }

    // Returns the bytes, or null for a missing or unsafe name. The name
    // check is what stops "../../config.txt" from escaping data/photos.
    public byte[] readPhoto(String fileName) {
        if (!isSafePhotoName(fileName)) {
            return null;
        }
        File file = new File(getPhotoDir(), fileName);
        if (!file.isFile()) {
            return null;
        }
        try {
            return Files.readAllBytes(file.toPath());
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isSafePhotoName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        String clean = name.trim();
        if (clean.indexOf('/') >= 0 || clean.indexOf('\\') >= 0
                || clean.indexOf(':') >= 0 || clean.indexOf("..") >= 0) {
            return false;
        }
        String lower = clean.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png");
    }

    // Sniffs the magic bytes instead of trusting the client's file name.
    private String photoExtension(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89
                && (bytes[1] & 0xFF) == 0x50 && (bytes[2] & 0xFF) == 0x4E
                && (bytes[3] & 0xFF) == 0x47) {
            return "png";
        }
        return null;
    }

    private String sanitisePhotoPart(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "spot";
        }
        String result = "";
        String trimmed = text.trim();
        for (int i = 0; i < trimmed.length() && result.length() < 24; i++) {
            char c = trimmed.charAt(i);
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9');
            result += safe ? c : '_';
        }
        return result.isEmpty() ? "spot" : result;
    }

    // A corrupt coordinate must never stop a file from loading; it simply
    // becomes 0,0 (unknown) and the GUI falls back to the area name.
    private double parseCoord(String text) {
        try {
            double value = Double.parseDouble(text.trim());
            return Double.isNaN(value) || Double.isInfinite(value) ? 0.0 : value;
        } catch (RuntimeException e) {
            return 0.0;
        }
    }

    // Auto-load on startup. Missing files are tolerated (first run).
    public void loadAll(BaliEcoManager manager) {
        loadUsers(manager);
        loadSpots(manager);
        loadEvents(manager);
        loadLogs(manager);
        loadFavorites(manager);
    }

    // favorites.txt: UserID|EventID - one liked event per line.
    private void loadFavorites(BaliEcoManager manager) {
        loadLines("favorites.txt", new LineHandler() {
            public void handle(String line, BaliEcoManager m) {
                String[] parts = line.split("\\|", -1);
                if (parts.length >= 2) {
                    m.addLoadedFavorite(parts[0], parts[1]);
                }
            }
        }, manager);
    }

    public void saveFavorites(BaliEcoManager manager) {
        saveLines("favorites.txt", new SaveHandler() {
            public String toLine(BaliEcoManager m, int i) {
                return m.getFavoriteLineAt(i);
            }
        }, manager.getFavoriteCount(), manager);
    }

    private void loadUsers(BaliEcoManager manager) {
        loadLines("users.txt", new LineHandler() {
            public void handle(String line, BaliEcoManager m) {
                String[] parts = line.split("\\|", -1);
                // Old files have 5 fields (ROLE|UserID|Name|Points|Level);
                // after the auth migration every line has 7, ending in
                // |passwordSalt|passwordHash. split with -1 keeps trailing
                // empty fields, so a legacy-less line reads as
                // ...|0|1|| - parts.length 7, both extras "".
                if (parts.length >= 5) {
                    String salt = parts.length >= 7 ? parts[5].trim() : "";
                    String hash = parts.length >= 7 ? parts[6].trim() : "";
                    User user = createUser(parts[0], parts[1], parts[2],
                            Integer.parseInt(parts[3]), salt, hash);
                    // Field 8 = profile picture file name (newer files only).
                    if (user != null && parts.length >= 8) {
                        user.setAvatarPhoto(parts[7]);
                    }
                    // Fields 9-10 = daily streak (newer files only).
                    if (user != null && parts.length >= 10) {
                        int days = 0;
                        try {
                            days = Integer.parseInt(parts[8].trim());
                        } catch (NumberFormatException e) {
                            days = 0;
                        }
                        user.setStreak(days, parts[9]);
                    }
                    if (user != null) {
                        m.addLoadedUser(user);
                    }
                }
            }
        }, manager);
    }

    // Builds the role subclass, then attaches stored credentials. The four
    // subclasses stay untouched (Member 1 ownership: they only forward the
    // 3-arg super(...)), so credentials go through setPasswordCredentials.
    // Empty salt/hash = legacy account with no password yet (first login
    // sets one); the model normalises null, so hand-edited files are safe.
    private User createUser(String role, String userId, String name, int points,
            String passwordSalt, String passwordHash) {
        User user;
        if ("LOCAL".equals(role)) {
            user = new LocalVolunteer(userId, name, points);
        } else if ("TOURIST".equals(role)) {
            user = new TouristVolunteer(userId, name, points);
        } else if ("ORGANIZER".equals(role)) {
            user = new Organizer(userId, name, points);
        } else if ("GOV".equals(role)) {
            user = new GovEmployee(userId, name, points);
        } else {
            return null;
        }
        user.setPasswordCredentials(passwordSalt, passwordHash);
        return user;
    }

    private void loadSpots(BaliEcoManager manager) {
        loadLines("spots.txt", new LineHandler() {
            public void handle(String line, BaliEcoManager m) {
                String[] parts = line.split("\\|", -1);
                // Old files have 6 (BIN) or 7 (DIRTY) fields; files written
                // after the map redesign add |lat|lng at the end (8 / 9):
                // missing coordinates mean "unknown location" (0,0).
                if (parts.length >= 6) {
                    BaliSpot spot;
                    if ("BIN".equals(parts[0])) {
                        double lat = parts.length >= 8 ? parseCoord(parts[6]) : 0.0;
                        double lng = parts.length >= 8 ? parseCoord(parts[7]) : 0.0;
                        spot = new BinSpot(parts[1], parts[2], parts[3], parts[4], lat, lng);
                    } else if ("DIRTY".equals(parts[0]) && parts.length >= 7) {
                        double lat = parts.length >= 9 ? parseCoord(parts[7]) : 0.0;
                        double lng = parts.length >= 9 ? parseCoord(parts[8]) : 0.0;
                        spot = new DirtySpot(parts[1], parts[2], parts[3],
                                parts[4], parts[5], parts[6], lat, lng);
                    } else {
                        spot = null;
                    }
                    if (spot != null) {
                        m.addLoadedSpot(spot);
                    }
                }
            }
        }, manager);
    }

    private void loadEvents(BaliEcoManager manager) {
        loadLines("events.txt", new LineHandler() {
            public void handle(String line, BaliEcoManager m) {
                String[] parts = line.split("\\|", -1);
                if (parts.length >= 7) {
                    // EventID|Title|Category|Date|MaxCap|Count|P1,P2[|lat|lng[|Points|Org|Status]]
                    // Tolerates old 7-field, 9-field and new 12-field lines.
                    double lat = parts.length >= 9 ? parseCoord(parts[7]) : 0.0;
                    double lng = parts.length >= 9 ? parseCoord(parts[8]) : 0.0;
                    CleanupEvent event = new CleanupEvent(parts[0], parts[1], parts[2],
                            parts[3], Integer.parseInt(parts[4]), lat, lng);
                    // Subak redesign: ...|Points|OrganizerID|Status appended at
                    // the end (12 fields). Older 7/9-field lines load as
                    // 0 points, unknown organizer, OPEN.
                    if (parts.length >= 12) {
                        try {
                            event.setRewardPoints(Integer.parseInt(parts[9].trim()));
                        } catch (NumberFormatException e) {
                            event.setRewardPoints(0);
                        }
                        String organizer = parts[10].trim();
                        event.setOrganizerId("NONE".equals(organizer) ? "" : organizer);
                        if ("COMPLETED".equals(parts[11].trim())) {
                            event.markCompleted();
                        }
                    }
                    // Field 13 = cover poster file name ("NONE" = none).
                    if (parts.length >= 13) {
                        event.setPosterPhoto(parts[12]);
                    }
                    String csv = parts[6];
                    if (!"NONE".equals(csv) && !csv.isEmpty()) {
                        // rebuild the participant list from the comma-separated
                        // tail using addParticipant (kept in sync by case count)
                        String current = "";
                        for (int i = 0; i <= csv.length(); i++) {
                            if (i == csv.length() || csv.charAt(i) == ',') {
                                String id = current.trim();
                                if (!id.isEmpty()) {
                                    event.addParticipant(id);
                                }
                                current = "";
                            } else {
                                current += csv.charAt(i);
                            }
                        }
                    }
                    m.addLoadedEvent(event);
                }
            }
        }, manager);
    }

    private void loadLogs(BaliEcoManager manager) {
        loadLines("logs.txt", new LineHandler() {
            public void handle(String line, BaliEcoManager m) {
                String[] parts = line.split("\\|", -1);
                if (parts.length >= 6) {
                    // LogID|UserID|EventID|TrashType|WeightKg|PointsEarned
                    m.addLoadedLog(new TrashLog(parts[0], parts[1], parts[2],
                            parts[3], Double.parseDouble(parts[4]),
                            Integer.parseInt(parts[5])));
                }
            }
        }, manager);
    }

    // Reads one .txt file line by line, skipping blanks; a missing file is
    // a first run and a corrupted line only warns (app still runs).
    private void loadLines(String fileName, LineHandler handler, BaliEcoManager manager) {
        File f = new File(DATA_DIR, fileName);
        if (!f.exists()) {
            return;
        }
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8));
            String line = reader.readLine();
            while (line != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    try {
                        handler.handle(line, manager);
                    } catch (RuntimeException e) {
                        System.err.println("Warning: skipping bad line in " + fileName
                                + " - " + e.getMessage());
                    }
                }
                line = reader.readLine();
            }
            reader.close();
        } catch (Exception e) {
            System.err.println("Warning: failed loading " + fileName + " - " + e.getMessage());
        }
    }

    // Callback so each loader stays small without java.util collections.
    interface LineHandler {
        void handle(String line, BaliEcoManager manager);
    }

    // users.txt: ROLE|UserID|Name|Points|Level|Salt|Hash|AvatarPhoto|StreakDays|LastStreakDate
    // (via Member 1's toFileString)
    public void saveUsers(BaliEcoManager manager) {
        saveLines("users.txt", new SaveHandler() {
            public String toLine(BaliEcoManager m, int i) {
                return m.getUserAt(i).toFileString();
            }
        }, manager.getUserCount(), manager);
    }

    // spots.txt: BIN|...|NONE or DIRTY|...|PhotoPath (via toFileString)
    public void saveSpots(BaliEcoManager manager) {
        saveLines("spots.txt", new SaveHandler() {
            public String toLine(BaliEcoManager m, int i) {
                return m.getSpotAt(i).toFileString();
            }
        }, manager.getSpotCount(), manager);
    }

    // events.txt: EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|Org|Status|Poster
    public void saveEvents(BaliEcoManager manager) {
        saveLines("events.txt", new SaveHandler() {
            public String toLine(BaliEcoManager m, int i) {
                return m.getEventAt(i).toFileString();
            }
        }, manager.getEventCount(), manager);
    }

    // logs.txt: LogID|UserID|EventID|TrashType|WeightKg|PointsEarned
    public void saveLogs(BaliEcoManager manager) {
        saveLines("logs.txt", new SaveHandler() {
            public String toLine(BaliEcoManager m, int i) {
                return m.getLogAt(i).toFileString();
            }
        }, manager.getLogCount(), manager);
    }

    private interface SaveHandler {
        String toLine(BaliEcoManager manager, int index);
    }

    // Atomic save: write to <file>.tmp, flush + checkError() to detect real
    // write failures, then rename over the target. A crash mid-write can
    // only leave the .tmp orphaned, never a truncated data file.
    private void saveLines(String fileName, SaveHandler handler, int count,
            BaliEcoManager manager) {
        File target = new File(DATA_DIR, fileName);
        File tmp = new File(DATA_DIR, fileName + ".tmp");
        PrintWriter writer = null;
        try {
            writer = new PrintWriter(new OutputStreamWriter(
                    new FileOutputStream(tmp), StandardCharsets.UTF_8));
            for (int i = 0; i < count; i++) {
                writer.println(handler.toLine(manager, i));
            }
            writer.flush();
            if (writer.checkError()) {
                throw new IOException("write error (disk full or file locked?)");
            }
            writer.close();
            writer = null;
            // File.renameTo fails on Windows when the target exists, so the
            // atomic swap uses Files.move with REPLACE_EXISTING instead.
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            System.err.println("WARNING: " + fileName + " may not have been saved - "
                    + e.getMessage() + ". Your change is in memory only.");
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
    }

    // ai_log.txt: append every successful AI reply with timestamp and item.
    public void appendAiLog(String item, String reply) {
        PrintWriter writer = null;
        try {
            Writer out = new OutputStreamWriter(
                    new FileOutputStream(new File(DATA_DIR, "ai_log.txt"), true),
                    StandardCharsets.UTF_8);
            writer = new PrintWriter(out);
            writer.println(System.currentTimeMillis() + "|" + item + "|" + reply.replace("\n", " "));
            writer.flush();
            if (writer.checkError()) {
                System.err.println("WARNING: ai_log.txt append failed (disk full or locked?).");
            }
        } catch (Exception e) {
            System.err.println("Warning: failed appending ai_log.txt - " + e.getMessage());
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
    }

    public void writeSummaryReport(String reportText) {
        File target = new File(DATA_DIR, "cleanup_report.txt");
        File tmp = new File(DATA_DIR, "cleanup_report.txt.tmp");
        PrintWriter writer = null;
        try {
            writer = new PrintWriter(new OutputStreamWriter(
                    new FileOutputStream(tmp), StandardCharsets.UTF_8));
            writer.println(reportText);
            writer.flush();
            if (writer.checkError()) {
                throw new IOException("write error (disk full or file locked?)");
            }
            writer.close();
            writer = null;
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            System.err.println("WARNING: cleanup_report.txt may not have been saved - "
                    + e.getMessage());
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
    }
}
