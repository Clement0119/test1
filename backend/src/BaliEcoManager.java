import exceptions.DuplicateJoinException;
import exceptions.EventClosedException;
import exceptions.EventFullException;
import exceptions.InvalidTrashInputException;
import exceptions.MissingEvidenceException;
import exceptions.UnauthorizedAccessException;
import exceptions.UnverifiedEvidenceException;

// Core business logic (Member 2). Plain arrays + int counters only;
// linear search, Bubble Sort on a copied array for the leaderboard.
// Every mutating method saves to data/*.txt immediately via FileManager.
// Uses Member 1's model classes (calculateBonusPoints, canCreateEvent,
// canVerifyCleanup, markAsCleaned, getSpotType, toFileString).
public class BaliEcoManager {
    private static final int MAX_USERS = 100;
    private static final int MAX_SPOTS = 100;
    private static final int MAX_EVENTS = 50;
    private static final int MAX_LOGS = 200;
    // Organizer-set event reward range (Subak redesign).
    public static final int MAX_EVENT_POINTS = 200;

    private User[] users = new User[MAX_USERS];
    private int userCount = 0;
    private BaliSpot[] spots = new BaliSpot[MAX_SPOTS];
    private int spotCount = 0;
    private CleanupEvent[] events = new CleanupEvent[MAX_EVENTS];
    private int eventCount = 0;
    private TrashLog[] logs = new TrashLog[MAX_LOGS];
    private int logCount = 0;

    // AI verdicts for stored photos, kept in plain parallel arrays (no
    // Collections): verdictPhotos[i] -> verdictValues[i] = "rubbish|...",
    // "clean|..." or "unsure|...". reportDirtySpot refuses a photo that the
    // vision model already judged clean, so the rule holds even if a client
    // skips the check.
    private static final int MAX_VERDICTS = 200;
    private String[] verdictPhotos = new String[MAX_VERDICTS];
    private String[] verdictValues = new String[MAX_VERDICTS];
    private int verdictCount = 0;

    private FileManager fileManager;

    // Cloud sync layer (null = disabled: purely file-based, the original
    // behaviour). Set by SyncManager.attach before the server starts.
    private SyncManager sync;

    public BaliEcoManager(FileManager fileManager) {
        this.fileManager = fileManager;
        this.fileManager.loadAll(this);
    }

    // Attach/detach the sync layer. recordChange calls on the write
    // paths become no-ops while sync is null or DISABLED.
    public void setSync(SyncManager sync) {
        this.sync = sync;
    }

    // Every local write lands here. The row is stamped with the current
    // time and its JSON rebuilt (with updated_at), so other machines see
    // a newer cloud copy and take the change: without the stamp the cloud
    // row kept its creation time and later edits never reached anyone.
    void recordChange(String table, String rowId, String jsonRow, String photoFile) {
        if (sync != null) {
            sync.recordChange(table, rowId, stampRow(table, rowId, jsonRow), photoFile);
        }
    }

    // Sets updatedAt = now on the changed record and returns its fresh row
    // JSON. Photo-only entries and delete markers (empty JSON) pass through.
    private String stampRow(String table, String rowId, String jsonRow) {
        if (jsonRow == null || jsonRow.isEmpty()) {
            return jsonRow;
        }
        java.time.Instant now = java.time.Instant.now();
        if ("users".equals(table)) {
            User u = findUserById(rowId);
            if (u != null) {
                u.setUpdatedAt(now);
                return userRowJson(u);
            }
        } else if ("spots".equals(table)) {
            BaliSpot spot = findSpotById(rowId);
            if (spot != null) {
                spot.setUpdatedAt(now);
                return spotRowJson(spot);
            }
        } else if ("events".equals(table)) {
            CleanupEvent event = findEventById(rowId);
            if (event != null) {
                event.setUpdatedAt(now);
                return eventRowJson(event);
            }
        } else if ("trash_logs".equals(table)) {
            for (int i = 0; i < logCount; i++) {
                if (logs[i].getLogId().equals(rowId)) {
                    logs[i].setUpdatedAt(now);
                    return logRowJson(logs[i]);
                }
            }
        }
        return jsonRow;
    }

    // True once the cloud has the Subak columns (users.avatar_photo and
    // events.reward_points / organizer_id / status - see
    // docs/supabase/migration-subak.sql). Before that, rows are sent
    // without them so Supabase does not reject the whole write.
    private boolean cloudHasSubakColumns() {
        return sync != null && sync.hasSubakColumns();
    }

    // True once the cloud also has the streak and poster columns
    // (users.streak_days / last_streak_date, events.poster_photo - the
    // second part of migration-subak.sql).
    private boolean cloudHasStreakColumns() {
        return sync != null && sync.hasStreakColumns();
    }

    // Cloud photo download used by readSpotPhoto when the local copy is
    // missing (null when the sync layer is off or the object is absent).
    byte[] downloadCloudPhoto(String fileName) {
        if (sync == null) {
            return null;
        }
        return sync.downloadPhoto(fileName);
    }

    // ---------- AI photo verdicts ----------

    // Stores (or replaces) the verdict for one stored photo file name.
    public void recordPhotoVerdict(String photoFileName, String verdict) {
        if (photoFileName == null || photoFileName.trim().isEmpty()) {
            return;
        }
        String name = photoFileName.trim();
        for (int i = 0; i < verdictCount; i++) {
            if (name.equals(verdictPhotos[i])) {
                verdictValues[i] = verdict;
                return;
            }
        }
        int slot = verdictCount < MAX_VERDICTS ? verdictCount : MAX_VERDICTS - 1;
        verdictPhotos[slot] = name;
        verdictValues[slot] = verdict;
        if (verdictCount < MAX_VERDICTS) {
            verdictCount++;
        }
    }

    // "" when the photo was never checked (AI offline, or uploaded elsewhere).
    public String photoVerdict(String photoFileName) {
        if (photoFileName == null || photoFileName.trim().isEmpty()) {
            return "";
        }
        String name = photoFileName.trim();
        for (int i = 0; i < verdictCount; i++) {
            if (name.equals(verdictPhotos[i])) {
                return verdictValues[i] == null ? "" : verdictValues[i];
            }
        }
        return "";
    }

    // The server's rule for a dirty-spot report: a photo the vision model
    // explicitly judged "clean" is refused. An unchecked photo (AI offline)
    // or an "unsure" / "rubbish" verdict passes.
    public void checkEvidence(String photoFileName) throws UnverifiedEvidenceException {
        String verdict = photoVerdict(photoFileName);
        if (verdict.startsWith("clean")) {
            String detail = verdict.indexOf('|') >= 0
                    ? verdict.substring(verdict.indexOf('|') + 1) : "";
            throw new UnverifiedEvidenceException("The AI saw no rubbish in this photo"
                    + (detail.isEmpty() ? "" : ": " + detail));
        }
    }

    // ---------- load hooks used by FileManager during startup reload ----------
    // Records beyond capacity are dropped WITH a warning: without it, the
    // next save would silently rewrite the file without the dropped lines.

    public void addLoadedUser(User user) {
        if (userCount < MAX_USERS) {
            users[userCount] = user;
            userCount++;
        } else {
            System.err.println("WARNING: users.txt has more than " + MAX_USERS
                    + " records; " + user.getUserId() + " was dropped and will be "
                    + "erased from the file on the next save.");
        }
    }

    public void addLoadedSpot(BaliSpot spot) {
        if (spotCount < MAX_SPOTS) {
            spots[spotCount] = spot;
            spotCount++;
        } else {
            System.err.println("WARNING: spots.txt has more than " + MAX_SPOTS
                    + " records; " + spot.getSpotId() + " was dropped and will be "
                    + "erased from the file on the next save.");
        }
    }

    public void addLoadedEvent(CleanupEvent event) {
        if (eventCount < MAX_EVENTS) {
            events[eventCount] = event;
            eventCount++;
        } else {
            System.err.println("WARNING: events.txt has more than " + MAX_EVENTS
                    + " records; " + event.getEventId() + " was dropped and will be "
                    + "erased from the file on the next save.");
        }
    }

    public void addLoadedLog(TrashLog log) {
        if (logCount < MAX_LOGS) {
            logs[logCount] = log;
            logCount++;
        } else {
            System.err.println("WARNING: logs.txt has more than " + MAX_LOGS
                    + " records; " + log.getLogId() + " was dropped and will be "
                    + "erased from the file on the next save.");
        }
    }

    public int getUserCount() { return userCount; }
    public User getUserAt(int index) { return users[index]; }
    public int getSpotCount() { return spotCount; }
    public BaliSpot getSpotAt(int index) { return spots[index]; }
    public int getEventCount() { return eventCount; }
    public CleanupEvent getEventAt(int index) { return events[index]; }
    public int getLogCount() { return logCount; }
    public TrashLog getLogAt(int index) { return logs[index]; }

    // ---------- cloud sync merge (called by SyncManager.pullRemote) ----------
    // Last-write-wins by updated_at, EXCEPT a CLEANED spot never goes back
    // to PENDING. A local row newer than remote is pushed up (queued via
    // recordChange); a remote row newer or missing locally is applied and
    // the files rewritten by the caller (SyncManager).

    public java.time.Instant userUpdatedAt(String userId) {
        User u = findUserById(userId);
        return u == null ? null : u.getUpdatedAt();
    }

    public java.time.Instant spotUpdatedAt(String spotId) {
        BaliSpot s = findSpotById(spotId);
        return s == null ? null : s.getUpdatedAt();
    }

    public java.time.Instant eventUpdatedAt(String eventId) {
        CleanupEvent e = findEventById(eventId);
        return e == null ? null : e.getUpdatedAt();
    }

    public java.time.Instant logUpdatedAt(String logId) {
        for (int i = 0; i < logCount; i++) {
            if (logs[i].getLogId().equals(logId)) {
                return logs[i].getUpdatedAt();
            }
        }
        return null;
    }

    // Applies a remote user row when it is newer than the local copy
    // (or the user is unknown locally). A local-newer row is re-queued
    // for the next push instead.
    public void mergeRemoteUser(String userId, String role, String name, int points,
            String passwordSalt, String passwordHash, java.time.Instant updatedAt) {
        mergeRemoteUser(userId, role, name, points, passwordSalt, passwordHash,
                "", updatedAt);
    }

    // remoteAvatar: the cloud avatar_photo - a stored photo name, "NONE"
    // for no picture, or "" when unknown (column missing, or a row written
    // before the column existed). Unknown never overwrites the local value.
    public void mergeRemoteUser(String userId, String role, String name, int points,
            String passwordSalt, String passwordHash, String remoteAvatar,
            java.time.Instant updatedAt) {
        mergeRemoteUser(userId, role, name, points, passwordSalt, passwordHash,
                remoteAvatar, "", "", updatedAt);
    }

    // remoteStreakDays / remoteStreakDate: the cloud streak_days and
    // last_streak_date ("NONE" = never), "" when unknown - same rule as
    // the avatar: unknown never overwrites the local streak.
    public void mergeRemoteUser(String userId, String role, String name, int points,
            String passwordSalt, String passwordHash, String remoteAvatar,
            String remoteStreakDays, String remoteStreakDate,
            java.time.Instant updatedAt) {
        String streakDays = remoteStreakDays == null ? "" : remoteStreakDays.trim();
        String streakDate = remoteStreakDate == null ? "" : remoteStreakDate.trim();
        boolean streakKnown = !streakDays.isEmpty() && !streakDate.isEmpty();
        String avatar = remoteAvatar == null ? "" : remoteAvatar.trim();
        boolean avatarKnown = !avatar.isEmpty();
        String avatarValue = "NONE".equals(avatar) ? "" : avatar;
        User local = findUserById(userId);
        if (local != null && !local.getUpdatedAt().isBefore(updatedAt)) {
            if (local.getUpdatedAt().isAfter(updatedAt)) {
                queueRowForPush("users", userId, userRowJson(local));
            } else if (cloudLacksUserValues(local, avatarKnown, streakKnown)) {
                // the cloud row predates the columns: give it our values
                recordChange("users", userId, userRowJson(local), "");
            }
            return;                                  // local wins or equal
        }
        if (local == null) {
            User created = buildUser(role, userId, name, points);
            if (created == null) {
                return;                              // unknown role code: skip
            }
            created.setPasswordCredentials(passwordSalt, passwordHash);
            if (avatarKnown) {
                created.setAvatarPhoto(avatarValue);
            }
            if (streakKnown) {
                applyRemoteStreak(created, streakDays, streakDate);
            }
            created.setUpdatedAt(updatedAt);
            addLoadedUser(created);
            return;
        }
        // remote is newer: update the existing row in place
        local.setName(name);
        local.setPoints(points);
        local.setPasswordCredentials(passwordSalt, passwordHash);
        if (avatarKnown) {
            local.setAvatarPhoto(avatarValue);
        }
        if (streakKnown) {
            applyRemoteStreak(local, streakDays, streakDate);
        }
        local.setUpdatedAt(updatedAt);
        if (cloudLacksUserValues(local, avatarKnown, streakKnown)) {
            recordChange("users", userId, userRowJson(local), "");
        }
    }

    // True when the cloud row has no value for a column we can fill.
    private boolean cloudLacksUserValues(User local, boolean avatarKnown, boolean streakKnown) {
        boolean avatarMissing = !avatarKnown && cloudHasSubakColumns()
                && !local.getAvatarPhoto().isEmpty();
        boolean streakMissing = !streakKnown && cloudHasStreakColumns()
                && local.getStreakDays() > 0;
        return avatarMissing || streakMissing;
    }

    private void applyRemoteStreak(User user, String days, String date) {
        int count = 0;
        try {
            count = Integer.parseInt(days);
        } catch (NumberFormatException e) {
            return;                                  // bad cloud value: keep ours
        }
        user.setStreak(count, "NONE".equals(date) ? "" : date);
    }

    // Same merge for spots (BIN and DIRTY in one method; unused columns
    // arrive as "" for the other type). CLEANED is sticky: once either
    // copy says CLEANED, the merged status stays CLEANED.
    public void mergeRemoteSpot(String spotId, String type, String area, String desc,
            String bins, String reporterId, String status, String photo,
            double lat, double lng, java.time.Instant updatedAt) {
        BaliSpot local = findSpotById(spotId);
        // The stickiness check runs BEFORE the last-write-wins bail-out:
        // even when the local copy is newer, a remote CLEANED verdict for
        // a still-PENDING local spot is honoured (a cleaned beach stays
        // cleaned, regardless of which copy is fresher).
        if (local instanceof DirtySpot
                && "CLEANED".equals(status)
                && "PENDING".equals(((DirtySpot) local).getStatus())) {
            ((DirtySpot) local).setStatus("CLEANED");
        }
        if (local != null && !local.getUpdatedAt().isBefore(updatedAt)) {
            if (local.getUpdatedAt().isAfter(updatedAt)) {
                queueRowForPush("spots", spotId, spotRowJson(local));
            }
            return;
        }
        String mergedStatus = status;
        if (local instanceof DirtySpot) {
            String localStatus = ((DirtySpot) local).getStatus();
            if ("CLEANED".equals(localStatus) || "CLEANED".equals(status)) {
                mergedStatus = "CLEANED";            // sticky: cleaned stays cleaned
            }
        }
        if (local == null) {
            BaliSpot created;
            if ("BIN".equals(type)) {
                created = new BinSpot(spotId, area, desc, bins, lat, lng);
            } else if ("DIRTY".equals(type)) {
                created = new DirtySpot(spotId, area, desc, reporterId,
                        mergedStatus, photo, lat, lng);
            } else {
                return;                              // unknown spot type: skip
            }
            created.setUpdatedAt(updatedAt);
            addLoadedSpot(created);
            return;
        }
        // remote is newer: overwrite the shared/base fields in place.
        // A type change on the same id is not supported (ids are unique
        // per type in the app flow); the row keeps its concrete class.
        local.setAreaName(area);
        local.setDescription(desc);
        local.setLatitude(lat);
        local.setLongitude(lng);
        if (local instanceof BinSpot && !"BIN".equals(type)) {
            return;                                  // type mismatch: skip row
        }
        if (local instanceof DirtySpot) {
            DirtySpot dirty = (DirtySpot) local;
            if ("DIRTY".equals(type)) {
                dirty.setReportedByUserId(reporterId);
                dirty.setStatus(mergedStatus);
                dirty.setEvidencePhotoPath(photo);
            }
        }
        local.setUpdatedAt(updatedAt);
    }

    // Same merge for events; participants arrive as CSV ("U001,U002"/"NONE").
    public void mergeRemoteEvent(String eventId, String title, String category,
            String date, int maxCap, String participantsCsv,
            double lat, double lng, java.time.Instant updatedAt) {
        mergeRemoteEvent(eventId, title, category, date, maxCap, participantsCsv,
                lat, lng, "", "", "", updatedAt);
    }

    // The Subak fields arrive as text; "" means unknown (column missing or
    // a row written before it existed) and never overwrites local values.
    // remoteOrganizer is "NONE" for no organizer; remoteStatus is OPEN or
    // COMPLETED. COMPLETED is sticky like a CLEANED spot: an event that was
    // completed (and paid) anywhere never reopens.
    public void mergeRemoteEvent(String eventId, String title, String category,
            String date, int maxCap, String participantsCsv,
            double lat, double lng, String remoteReward, String remoteOrganizer,
            String remoteStatus, java.time.Instant updatedAt) {
        mergeRemoteEvent(eventId, title, category, date, maxCap, participantsCsv,
                lat, lng, remoteReward, remoteOrganizer, remoteStatus, "", updatedAt);
    }

    // remotePoster: the cloud poster_photo, "NONE" for none, "" unknown.
    public void mergeRemoteEvent(String eventId, String title, String category,
            String date, int maxCap, String participantsCsv,
            double lat, double lng, String remoteReward, String remoteOrganizer,
            String remoteStatus, String remotePoster, java.time.Instant updatedAt) {
        String poster = remotePoster == null ? "" : remotePoster.trim();
        boolean posterKnown = !poster.isEmpty();
        String reward = remoteReward == null ? "" : remoteReward.trim();
        String organizer = remoteOrganizer == null ? "" : remoteOrganizer.trim();
        String status = remoteStatus == null ? "" : remoteStatus.trim();
        boolean subakKnown = !reward.isEmpty() && !organizer.isEmpty() && !status.isEmpty();
        CleanupEvent local = findEventById(eventId);
        if (local != null && "COMPLETED".equals(status) && !local.isCompleted()) {
            local.markCompleted();                   // sticky, before last-write-wins
        }
        if (local != null && !local.getUpdatedAt().isBefore(updatedAt)) {
            if (local.getUpdatedAt().isAfter(updatedAt)) {
                queueRowForPush("events", eventId, eventRowJson(local));
            } else if (cloudLacksEventValues(local, subakKnown, posterKnown)) {
                // the cloud row predates the columns: give it our values
                recordChange("events", eventId, eventRowJson(local), "");
            }
            return;
        }
        if (local == null) {
            CleanupEvent created = new CleanupEvent(eventId, title, category,
                    date, maxCap, lat, lng);
            applyParticipantsCsv(created, participantsCsv);
            applySubakEventFields(created, reward, organizer, status);
            if (posterKnown) {
                created.setPosterPhoto(poster);
            }
            created.setUpdatedAt(updatedAt);
            addLoadedEvent(created);
            return;
        }
        // remote is newer: rebuild the participant list, keep the same object
        local.setTitle(title);
        local.setCategory(category);
        local.setDate(date);
        local.setMaxCapacity(maxCap);
        local.setLatitude(lat);
        local.setLongitude(lng);
        local.clearParticipants();
        applyParticipantsCsv(local, participantsCsv);
        applySubakEventFields(local, reward, organizer, status);
        if (posterKnown) {
            local.setPosterPhoto(poster);
        }
        local.setUpdatedAt(updatedAt);
        if (cloudLacksEventValues(local, subakKnown, posterKnown)) {
            recordChange("events", eventId, eventRowJson(local), "");
        }
    }

    private boolean cloudLacksEventValues(CleanupEvent local, boolean subakKnown,
            boolean posterKnown) {
        boolean subakMissing = !subakKnown && cloudHasSubakColumns() && hasSubakData(local);
        boolean posterMissing = !posterKnown && cloudHasStreakColumns()
                && !local.getPosterPhoto().isEmpty();
        return subakMissing || posterMissing;
    }

    // Applies the known Subak event fields ("" = unknown, left alone).
    private void applySubakEventFields(CleanupEvent event, String reward,
            String organizer, String status) {
        if (!reward.isEmpty()) {
            try {
                int points = Integer.parseInt(reward);
                if (points >= 0 && points <= MAX_EVENT_POINTS) {
                    event.setRewardPoints(points);
                }
            } catch (NumberFormatException e) {
                // a bad cloud value keeps the local reward
            }
        }
        if (!organizer.isEmpty()) {
            event.setOrganizerId("NONE".equals(organizer) ? "" : organizer);
        }
        if ("COMPLETED".equals(status) && !event.isCompleted()) {
            event.markCompleted();
        }
    }

    // True when the event carries anything the old cloud rows lack.
    private boolean hasSubakData(CleanupEvent event) {
        return event.getRewardPoints() > 0 || !event.getOrganizerId().isEmpty()
                || event.isCompleted();
    }

    // Same merge for trash logs. Logs are immutable once written, so the
    // merge only adds unknown ids (no in-place updates, no push-back).
    public void mergeRemoteLog(String logId, String userId, String eventId,
            String trashType, double weight, int pointsEarned, java.time.Instant updatedAt) {
        for (int i = 0; i < logCount; i++) {
            if (logs[i].getLogId().equals(logId)) {
                return;                              // already known
            }
        }
        TrashLog created = new TrashLog(logId, userId, eventId,
                trashType, weight, pointsEarned);
        created.setUpdatedAt(updatedAt);
        addLoadedLog(created);
    }

    // Replays a "U001,U002"/"NONE" csv into the event's participant array.
    private void applyParticipantsCsv(CleanupEvent event, String csv) {
        if (csv == null || csv.isEmpty() || "NONE".equals(csv)) {
            return;
        }
        String[] ids = csv.split(",");
        for (int i = 0; i < ids.length; i++) {
            String id = ids[i].trim();
            if (!id.isEmpty()) {
                event.addParticipant(id);
            }
        }
    }

    // Builds the role subclass for a synced user row (null on bad role).
    private User buildUser(String role, String userId, String name, int points) {
        if ("LOCAL".equals(role)) {
            return new LocalVolunteer(userId, name, points);
        }
        if ("TOURIST".equals(role)) {
            return new TouristVolunteer(userId, name, points);
        }
        if ("ORGANIZER".equals(role)) {
            return new Organizer(userId, name, points);
        }
        if ("GOV".equals(role)) {
            return new GovEmployee(userId, name, points);
        }
        return null;
    }

    // Row JSON builders shared by the merge push-back and the write paths.
    String userRowJson(User u) {
        String json = SupabaseClient.jsonObject(
                "user_id", SupabaseClient.jsonString(u.getUserId()),
                "role", SupabaseClient.jsonString(u.getRole()),
                "name", SupabaseClient.jsonString(u.getName()),
                "points", SupabaseClient.jsonNumber(u.getPoints()),
                "password_salt", SupabaseClient.jsonString(u.getPasswordSalt()),
                "password_hash", SupabaseClient.jsonString(u.getPasswordHash()));
        if (cloudHasSubakColumns()) {
            String avatar = u.getAvatarPhoto().isEmpty() ? "NONE" : u.getAvatarPhoto();
            json = withField(json, "avatar_photo", SupabaseClient.jsonString(avatar));
        }
        if (cloudHasStreakColumns()) {
            json = withField(json, "streak_days", SupabaseClient.jsonNumber(u.getStreakDays()));
            String date = u.getLastStreakDate().isEmpty() ? "NONE" : u.getLastStreakDate();
            json = withField(json, "last_streak_date", SupabaseClient.jsonString(date));
        }
        return withUpdatedAt(json, u.getUpdatedAt());
    }

    String spotRowJson(BaliSpot s) {
        String type = s instanceof BinSpot ? "BIN" : "DIRTY";
        String bins = s instanceof BinSpot ? ((BinSpot) s).getBinCategories() : "";
        String reporter = s instanceof DirtySpot ? ((DirtySpot) s).getReportedByUserId() : "";
        String status = s instanceof DirtySpot ? ((DirtySpot) s).getStatus() : "";
        String photo = s instanceof DirtySpot ? ((DirtySpot) s).getEvidencePhotoPath() : "";
        String json = SupabaseClient.jsonObject(
                "spot_id", SupabaseClient.jsonString(s.getSpotId()),
                "spot_type", SupabaseClient.jsonString(type),
                "area", SupabaseClient.jsonString(s.getAreaName()),
                "description", SupabaseClient.jsonString(s.getDescription()),
                "bin_categories", SupabaseClient.jsonString(bins),
                "reporter_id", SupabaseClient.jsonString(reporter),
                "status", SupabaseClient.jsonString(status),
                "photo_name", SupabaseClient.jsonString(photo),
                "lat", SupabaseClient.jsonNumber(s.getLatitude()),
                "lng", SupabaseClient.jsonNumber(s.getLongitude()));
        return withUpdatedAt(json, s.getUpdatedAt());
    }

    String eventRowJson(CleanupEvent e) {
        String json = SupabaseClient.jsonObject(
                "event_id", SupabaseClient.jsonString(e.getEventId()),
                "title", SupabaseClient.jsonString(e.getTitle()),
                "category", SupabaseClient.jsonString(e.getCategory()),
                "event_date", SupabaseClient.jsonString(e.getDate()),
                "max_capacity", SupabaseClient.jsonNumber(e.getMaxCapacity()),
                "participants", SupabaseClient.jsonString(e.getParticipantsCsv()),
                "lat", SupabaseClient.jsonNumber(e.getLatitude()),
                "lng", SupabaseClient.jsonNumber(e.getLongitude()));
        if (cloudHasSubakColumns()) {
            String organizer = e.getOrganizerId().isEmpty() ? "NONE" : e.getOrganizerId();
            json = withField(json, "reward_points", SupabaseClient.jsonNumber(e.getRewardPoints()));
            json = withField(json, "organizer_id", SupabaseClient.jsonString(organizer));
            json = withField(json, "status",
                    SupabaseClient.jsonString(e.isCompleted() ? "COMPLETED" : "OPEN"));
        }
        if (cloudHasStreakColumns()) {
            String poster = e.getPosterPhoto().isEmpty() ? "NONE" : e.getPosterPhoto();
            json = withField(json, "poster_photo", SupabaseClient.jsonString(poster));
        }
        return withUpdatedAt(json, e.getUpdatedAt());
    }

    String logRowJson(TrashLog l) {
        String json = SupabaseClient.jsonObject(
                "log_id", SupabaseClient.jsonString(l.getLogId()),
                "user_id", SupabaseClient.jsonString(l.getUserId()),
                "event_id", SupabaseClient.jsonString(l.getEventId()),
                "trash_type", SupabaseClient.jsonString(l.getTrashType()),
                "weight_kg", SupabaseClient.jsonNumber(l.getWeightKg()),
                "points_earned", SupabaseClient.jsonNumber(l.getPointsEarned()));
        return withUpdatedAt(json, l.getUpdatedAt());
    }

    // Adds one "key":value pair to a row object built by jsonObject.
    private static String withField(String json, String key, String jsonValue) {
        return json.substring(0, json.length() - 1) + ","
                + SupabaseClient.jsonString(key) + ":" + jsonValue + "}";
    }

    // Sends the row's own timestamp so the cloud copy is as new as the
    // change (a never-stamped legacy row keeps the cloud default, now()).
    private static String withUpdatedAt(String json, java.time.Instant at) {
        if (at == null || java.time.Instant.EPOCH.equals(at)) {
            return json;
        }
        return withField(json, "updated_at", SupabaseClient.jsonString(at.toString()));
    }

    // Pushes a local row that is already newer than the cloud copy,
    // keeping its timestamp (no re-stamp: it is not a new change).
    private void queueRowForPush(String table, String rowId, String jsonRow) {
        if (sync != null) {
            sync.recordChange(table, rowId, jsonRow, "");
        }
    }

    // ---------- ID generation from the highest existing numeric ID ----------

    // Scans loaded records so IDs keep increasing across restarts.
    private String nextId(String prefix, String[] existingIds, int count) {
        int highest = 0;
        for (int i = 0; i < count; i++) {
            String id = existingIds[i];
            if (id != null && id.startsWith(prefix) && id.length() > prefix.length()) {
                String digits = id.substring(prefix.length());
                if (isAllDigits(digits)) {
                    int value = Integer.parseInt(digits);
                    if (value > highest) {
                        highest = value;
                    }
                }
            }
        }
        return prefix + String.format("%03d", highest + 1);
    }

    private boolean isAllDigits(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private String nextUserId() {
        String[] ids = new String[userCount];
        for (int i = 0; i < userCount; i++) {
            ids[i] = users[i].getUserId();
        }
        return nextId("U", ids, userCount);
    }

    private String nextSpotId() {
        String[] ids = new String[spotCount];
        for (int i = 0; i < spotCount; i++) {
            ids[i] = spots[i].getSpotId();
        }
        return nextId("S", ids, spotCount);
    }

    private String nextEventId() {
        String[] ids = new String[eventCount];
        for (int i = 0; i < eventCount; i++) {
            ids[i] = events[i].getEventId();
        }
        return nextId("E", ids, eventCount);
    }

    private String nextLogId() {
        String[] ids = new String[logCount];
        for (int i = 0; i < logCount; i++) {
            ids[i] = logs[i].getLogId();
        }
        return nextId("L", ids, logCount);
    }

    // ---------- users ----------

    public User findUserById(String userId) {
        if (userId == null) {
            return null;
        }
        for (int i = 0; i < userCount; i++) {
            if (users[i].getUserId().equals(userId)) {
                return users[i];
            }
        }
        return null;
    }

    // Public spot lookup (used by the sync merge and the API layer).
    public BaliSpot findSpotById(String spotId) {
        if (spotId == null) {
            return null;
        }
        for (int i = 0; i < spotCount; i++) {
            if (spots[i].getSpotId().equals(spotId)) {
                return spots[i];
            }
        }
        return null;
    }

    // Legacy overload kept so ConsoleMenu / SmokeTest / old callers keep
    // compiling while Member 3 wires the password flow: registers the user
    // WITHOUT credentials (first login sets the password, same self-service
    // migration as pre-existing users).
    public User registerUser(String name, String role) {
        return registerUser(name, role, null);
    }

    // Returns the new user, or null for an invalid name/role or a password
    // shorter than MIN_PASSWORD_CHARS (callers map null to their contract
    // error; ApiServer distinguishes and reports the reason). The salted
    // hash is computed by PasswordUtil and stored via Member 1's
    // setPasswordCredentials, never in plain text.
    public User registerUser(String name, String role, String password) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        if (password != null && password.length() < MIN_PASSWORD_CHARS) {
            return null;
        }
        String trimmedName = name.trim();
        User user;
        if ("LOCAL".equals(role)) {
            user = new LocalVolunteer(nextUserId(), trimmedName, 0);
        } else if ("TOURIST".equals(role)) {
            user = new TouristVolunteer(nextUserId(), trimmedName, 0);
        } else if ("ORGANIZER".equals(role)) {
            user = new Organizer(nextUserId(), trimmedName, 0);
        } else if ("GOV".equals(role)) {
            user = new GovEmployee(nextUserId(), trimmedName, 0);
        } else {
            return null;
        }
        if (userCount >= MAX_USERS) {
            throw new IllegalStateException("User storage is full ("
                    + MAX_USERS + "); cannot register " + trimmedName);
        }
        if (password != null) {
            String salt = PasswordUtil.newSalt();
            user.setPasswordCredentials(salt, PasswordUtil.hash(password, salt));
        }
        users[userCount] = user;
        userCount++;
        fileManager.saveUsers(this);
        recordChange("users", user.getUserId(), userRowJson(user), "");
        return user;
    }

    // ---------- password authentication (public-auth hardening) ----------

    // Returns the user on success, null on any failure (unknown ID, wrong
    // password, or a legacy account whose setup password was too short).
    // Callers report a generic "invalid user ID or password" so an
    // attacker cannot probe which IDs exist.
    //
    // Legacy migration: a user loaded from an old 5-field users.txt line
    // has no stored password (hasPassword() == false). The FIRST
    // successful login with a password of at least MIN_PASSWORD_CHARS
    // stores its salted hash and persists it - self-service migration,
    // no admin action and no data loss. Until that first login the
    // account still accepts this one-time setup; afterwards the normal
    // verify() path applies.
    public User authenticate(String userId, String password) {
        User user = findUserById(userId);
        if (user == null || password == null) {
            return null;
        }
        if (!user.hasPassword()) {
            if (password.length() < MIN_PASSWORD_CHARS) {
                return null;
            }
            String salt = PasswordUtil.newSalt();
            user.setPasswordCredentials(salt, PasswordUtil.hash(password, salt));
            fileManager.saveUsers(this);
            recordChange("users", user.getUserId(), userRowJson(user), "");
            return user;
        }
        if (!PasswordUtil.verify(password, user.getPasswordSalt(), user.getPasswordHash())) {
            return null;
        }
        return user;
    }

    // ---------- session store (plain arrays + int counter) ----------
    // Parallel arrays, exactly like CleanupEvent's participant list: no
    // Collections. Tokens are 32-hex-char random strings from
    // PasswordUtil.newToken(); the expiry timestamp keeps the 24-hour
    // rule. Sessions live in memory only - a restart logs everyone out,
    // which is the safe default for a plain-HTTP demo deployment.

    private static final int MAX_SESSIONS = 500;
    private static final long SESSION_LIFETIME_MS = 24L * 60L * 60L * 1000L;
    private static final int MIN_PASSWORD_CHARS = 6;

    private String[] sessionTokens = new String[MAX_SESSIONS];
    private String[] sessionUserIds = new String[MAX_SESSIONS];
    private long[] sessionExpiresAt = new long[MAX_SESSIONS];
    private int sessionCount = 0;

    // Creates a session and returns its token, or null when the user does
    // not exist. Expired sessions are pruned first; if the store is still
    // full afterwards, the oldest session is evicted (left-shift idiom,
    // same as every other deletion in this class) so a login can never
    // fail just because inactive sessions pile up.
    public String createSession(String userId) {
        if (findUserById(userId) == null) {
            return null;
        }
        pruneExpiredSessions();
        if (sessionCount >= MAX_SESSIONS) {
            removeSessionAt(0);
        }
        String token = PasswordUtil.newToken();
        sessionTokens[sessionCount] = token;
        sessionUserIds[sessionCount] = userId;
        sessionExpiresAt[sessionCount] = System.currentTimeMillis() + SESSION_LIFETIME_MS;
        sessionCount++;
        return token;
    }

    // Returns the userId the token belongs to, or null for an unknown,
    // expired, or revoked token. This is the single check ApiServer
    // performs on every token-authenticated call.
    public String resolveSession(String token) {
        if (token == null || token.trim().isEmpty()) {
            return null;
        }
        String trimmed = token.trim();
        long now = System.currentTimeMillis();
        for (int i = 0; i < sessionCount; i++) {
            if (trimmed.equals(sessionTokens[i])) {
                if (now >= sessionExpiresAt[i]) {
                    removeSessionAt(i);
                    return null;
                }
                return sessionUserIds[i];
            }
        }
        return null;
    }

    // Logout: removes the session for this token (no-op when unknown).
    public void invalidateSession(String token) {
        if (token == null) {
            return;
        }
        String trimmed = token.trim();
        for (int i = 0; i < sessionCount; i++) {
            if (trimmed.equals(sessionTokens[i])) {
                removeSessionAt(i);
                return;
            }
        }
    }

    // Left-shift deletion over parallel arrays: everything after the
    // removed slot moves up one, count drops. O(n) like the rest of the
    // store; n <= 500 so this is instant at demo scale.
    private void removeSessionAt(int index) {
        for (int i = index; i < sessionCount - 1; i++) {
            sessionTokens[i] = sessionTokens[i + 1];
            sessionUserIds[i] = sessionUserIds[i + 1];
            sessionExpiresAt[i] = sessionExpiresAt[i + 1];
        }
        sessionCount--;
        sessionTokens[sessionCount] = null;
        sessionUserIds[sessionCount] = null;
    }

    // Drops every session whose 24 hours are over, using the same
    // left-shift loop; called by createSession so growth self-cleans.
    private void pruneExpiredSessions() {
        long now = System.currentTimeMillis();
        for (int i = sessionCount - 1; i >= 0; i--) {
            if (now >= sessionExpiresAt[i]) {
                removeSessionAt(i);
            }
        }
    }

    // ---------- leaderboard (Bubble Sort on a copied array) ----------

    // Lines: Rank|Name|Role|Points|Level|Badge|Tier|AvatarPhoto, or "" when
    // no users exist. Tier and avatar are appended last so older readers of
    // the first fields still work.
    public String getLeaderboard() {
        if (userCount == 0) {
            return "";
        }
        User[] sorted = new User[userCount];
        for (int i = 0; i < userCount; i++) {
            sorted[i] = users[i];
        }
        for (int i = 0; i < sorted.length - 1; i++) {
            for (int j = 0; j < sorted.length - 1 - i; j++) {
                if (sorted[j].getPoints() < sorted[j + 1].getPoints()) {
                    User temp = sorted[j];
                    sorted[j] = sorted[j + 1];
                    sorted[j + 1] = temp;
                }
            }
        }
        String result = "";
        for (int i = 0; i < sorted.length; i++) {
            User u = sorted[i];
            if (i > 0) {
                result += "\n";
            }
            result += (i + 1) + "|" + u.getName() + "|" + u.getRole() + "|"
                    + u.getPoints() + "|" + u.getLevel() + "|" + u.getBadgeName()
                    + "|" + u.getTierName() + "|" + u.getAvatarPhoto();
        }
        return result;
    }

    // ---------- tiers (Subak redesign) ----------

    // Lines: Tier|Name|MinLevel|MaxLevel|Meaning|Reward (MaxLevel "+" for
    // the top tier). The rule itself lives in User.tierForLevel.
    public String getTiersText() {
        String result = "";
        for (int i = 0; i < User.TIER_NAMES.length; i++) {
            if (i > 0) {
                result += "\n";
            }
            String max = i + 1 < User.TIER_MIN_LEVEL.length
                    ? String.valueOf(User.TIER_MIN_LEVEL[i + 1] - 1) : "+";
            result += (i + 1) + "|" + User.TIER_NAMES[i] + "|" + User.TIER_MIN_LEVEL[i]
                    + "|" + max + "|" + User.TIER_MEANINGS[i] + "|" + User.TIER_REWARDS[i];
        }
        return result;
    }

    // ---------- spots ----------

    // Lines per the spots.txt schema, or "" when no spots exist.
    public String getAllSpotsText() {
        if (spotCount == 0) {
            return "";
        }
        String result = "";
        for (int i = 0; i < spotCount; i++) {
            if (i > 0) {
                result += "\n";
            }
            result += spots[i].toFileString();
        }
        return result;
    }

    // Returns the new BinSpot, or throws UnauthorizedAccessException when the
    // user is missing or cannot verify cleanups (GovEmployee only).
    public BinSpot addBinSpot(String userId, String area, String desc, String bins)
            throws UnauthorizedAccessException {
        return addBinSpot(userId, area, desc, bins, 0.0, 0.0);
    }

    // Map-aware overload: the pin position comes from the GUI (GPS or tap).
    // An invalid pair is normalised to 0,0 = unknown by the model.
    public BinSpot addBinSpot(String userId, String area, String desc, String bins,
            double latitude, double longitude) throws UnauthorizedAccessException {
        User user = findUserById(userId);
        if (user == null || !user.canVerifyCleanup()) {
            throw new UnauthorizedAccessException("Only Gov Employees can add bin spots");
        }
        String safeArea = area == null ? "" : area.trim();
        String safeDesc = desc == null ? "" : desc.trim();
        String safeBins = bins == null || bins.trim().isEmpty() ? "General" : bins.trim();
        safeBins = safeBins.replace("|", "/");   // '|' would corrupt spots.txt
        if (spotCount >= MAX_SPOTS) {
            throw new IllegalStateException("Spot storage is full ("
                    + MAX_SPOTS + "); cannot add bin spot " + safeArea);
        }
        BinSpot spot = new BinSpot(nextSpotId(), safeArea, safeDesc, safeBins,
                latitude, longitude);
        spots[spotCount] = spot;
        spotCount++;
        fileManager.saveSpots(this);
        recordChange("spots", spot.getSpotId(), spotRowJson(spot), "");
        return spot;
    }

    // Returns the new DirtySpot, or null when area or description is blank
    // (caller maps to ERROR|InvalidInput|Area and description required).
    public DirtySpot reportDirtySpot(String userId, String area, String desc) {
        return reportDirtySpot(userId, area, desc, "", 0.0, 0.0);
    }

    // Map-aware overload: the reporter's camera picture (stored file name)
    // and the pin position are carried into the DirtySpot.
    public DirtySpot reportDirtySpot(String userId, String area, String desc,
            String photoFileName, double latitude, double longitude) {
        String safeArea = area == null ? "" : area.trim();
        String safeDesc = desc == null ? "" : desc.trim();
        if (safeArea.isEmpty() || safeDesc.isEmpty()) {
            return null;
        }
        // reporter must be a registered user; anonymous reports are rejected
        if (findUserById(userId) == null) {
            return null;
        }
        if (spotCount >= MAX_SPOTS) {
            throw new IllegalStateException("Spot storage is full ("
                    + MAX_SPOTS + "); cannot report dirty spot " + safeArea);
        }
        String safePhoto = photoFileName == null ? "" : photoFileName.trim();
        DirtySpot spot = new DirtySpot(nextSpotId(), safeArea, safeDesc,
                userId, "PENDING", safePhoto, latitude, longitude);
        spots[spotCount] = spot;
        spotCount++;
        fileManager.saveSpots(this);
        recordChange("spots", spot.getSpotId(), spotRowJson(spot), safePhoto);
        return spot;
    }

    // Marks a PENDING dirty spot CLEANED. Points are only ever awarded once:
    // already-CLEANED spots are rejected before any validation runs.
    public String verifyDirtySpot(String userId, String spotId, String photoPath)
            throws MissingEvidenceException, UnauthorizedAccessException {
        User verifier = findUserById(userId);
        if (verifier == null || !verifier.canVerifyCleanup()) {
            throw new UnauthorizedAccessException("Only Gov Employees can verify cleanups");
        }
        DirtySpot spot = findDirtySpotById(spotId);
        if (spot == null) {
            return null;
        }
        if ("CLEANED".equals(spot.getStatus())) {
            throw new UnauthorizedAccessException("Spot already cleaned; no points awarded");
        }
        if (photoPath == null || photoPath.trim().isEmpty()) {
            throw new MissingEvidenceException("Valid .jpg/.png photo path required");
        }
        String trimmed = photoPath.trim();
        // A Windows path is copied into data/photos/ so other users can open
        // it; a bare stored file name is kept as it is.
        String stored = trimmed;
        if (trimmed.indexOf('\\') >= 0 || trimmed.indexOf('/') >= 0) {
            try {
                byte[] bytes = java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get(trimmed));
                String name = fileManager.storePhoto(bytes, spotId);
                if (name != null) {
                    stored = name;
                }
            } catch (Exception e) {
                // keep the original path: the extension check below decides
            }
        }
        String lower = stored.toLowerCase();
        if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg") && !lower.endsWith(".png")) {
            throw new MissingEvidenceException("Valid .jpg/.png photo path required");
        }
        spot.markAsCleaned(stored);
        // +15 REPORT_VERIFIED goes to the original reporter (LocalVolunteers
        // only; calculateBonusPoints returns 0 for every other role).
        User reporter = findUserById(spot.getReportedByUserId());
        if (reporter != null) {
            awardPoints(reporter, reporter.calculateBonusPoints("REPORT_VERIFIED"));
        }
        // +30 VERIFY_CLEANUP for the Gov verifier.
        awardPoints(verifier, verifier.calculateBonusPoints("VERIFY_CLEANUP"));
        fileManager.saveSpots(this);
        fileManager.saveUsers(this);
        recordChange("spots", spot.getSpotId(), spotRowJson(spot),
                spot.getEvidencePhotoPath());
        recordChange("users", verifier.getUserId(), userRowJson(verifier), "");
        if (reporter != null) {
            recordChange("users", reporter.getUserId(), userRowJson(reporter), "");
        }
        return "Spot marked CLEANED";
    }

    private DirtySpot findDirtySpotById(String spotId) {
        if (spotId == null) {
            return null;
        }
        for (int i = 0; i < spotCount; i++) {
            if ("DIRTY".equals(spots[i].getSpotType())
                    && spots[i].getSpotId().equals(spotId)) {
                return (DirtySpot) spots[i];
            }
        }
        return null;
    }

    // ---------- events ----------

    // Lines: EventID|Title|Category|Date|MaxCap|Count|P1,P2, or "" when none.
    public String getEventsText() {
        if (eventCount == 0) {
            return "";
        }
        String result = "";
        for (int i = 0; i < eventCount; i++) {
            if (i > 0) {
                result += "\n";
            }
            result += events[i].toFileString();
        }
        return result;
    }

    // Returns the new event, null for bad input, or throws
    // UnauthorizedAccessException when the user cannot create events.
    public CleanupEvent createEvent(String userId, String title, String category,
            String date, int maxCap) throws UnauthorizedAccessException {
        return createEvent(userId, title, category, date, maxCap, 0.0, 0.0);
    }

    // Map-aware overload: the organizer picks the meeting point on the map.
    public CleanupEvent createEvent(String userId, String title, String category,
            String date, int maxCap, double latitude, double longitude)
            throws UnauthorizedAccessException {
        return createEvent(userId, title, category, date, maxCap, latitude, longitude, 0);
    }

    // Subak overload: the organizer also sets the reward points
    // (0..MAX_EVENT_POINTS) and is recorded as the event's organizer.
    // Out-of-range points return null like any other bad input.
    public CleanupEvent createEvent(String userId, String title, String category,
            String date, int maxCap, double latitude, double longitude, int rewardPoints)
            throws UnauthorizedAccessException {
        return createEvent(userId, title, category, date, maxCap, latitude, longitude,
                rewardPoints, "");
    }

    // Poster overload: posterPhoto is a photo the organizer uploaded
    // through POST /api/photo ("" = none). Someone else's photo returns
    // null like any other bad input.
    public CleanupEvent createEvent(String userId, String title, String category,
            String date, int maxCap, double latitude, double longitude, int rewardPoints,
            String posterPhoto) throws UnauthorizedAccessException {
        if (rewardPoints < 0 || rewardPoints > MAX_EVENT_POINTS) {
            return null;
        }
        User user = findUserById(userId);
        if (user == null || !user.canCreateEvent()) {
            throw new UnauthorizedAccessException("Only Organizers can create events");
        }
        String poster = posterPhoto == null ? "" : posterPhoto.trim();
        if (!poster.isEmpty() && !isOwnPhoto(user, poster)) {
            return null;
        }
        String safeTitle = title == null ? "" : title.trim();
        String safeCategory = category == null ? "" : category.trim();
        String safeDate = date == null ? "" : date.trim();
        if (safeTitle.isEmpty() || safeCategory.isEmpty() || safeDate.isEmpty() || maxCap < 1) {
            return null;
        }
        if (eventCount >= MAX_EVENTS) {
            throw new IllegalStateException("Event storage is full ("
                    + MAX_EVENTS + "); cannot create event " + safeTitle);
        }
        CleanupEvent event = new CleanupEvent(nextEventId(), safeTitle, safeCategory,
                safeDate, maxCap, latitude, longitude);
        event.setRewardPoints(rewardPoints);
        event.setOrganizerId(user.getUserId());
        event.setPosterPhoto(poster);
        events[eventCount] = event;
        eventCount++;
        // +50 HOST_EVENT, awarded only to Organizers.
        awardPoints(user, user.calculateBonusPoints("HOST_EVENT"));
        fileManager.saveEvents(this);
        fileManager.saveUsers(this);
        recordChange("events", event.getEventId(), eventRowJson(event), "");
        recordChange("users", user.getUserId(), userRowJson(user), "");
        return event;
    }

    // Duplicate join is checked BEFORE capacity so a repeat member is never
    // told the event is full (which would hide the real reason).
    // A completed event takes no new participants (EventClosedException).
    public String joinEvent(String userId, String eventId)
            throws DuplicateJoinException, EventFullException, EventClosedException {
        User user = findUserById(userId);
        if (user == null) {
            return null;
        }
        CleanupEvent event = findEventById(eventId);
        if (event == null) {
            return null;
        }
        if (event.hasParticipant(userId)) {
            throw new DuplicateJoinException("Already joined this event");
        }
        if (event.isCompleted()) {
            throw new EventClosedException("This event is already completed");
        }
        if (event.isFull()) {
            throw new EventFullException("Event is already full!");
        }
        event.addParticipant(userId);
        // +20 JOIN_EVENT, awarded only to TouristVolunteers.
        awardPoints(user, user.calculateBonusPoints("JOIN_EVENT"));
        fileManager.saveEvents(this);
        fileManager.saveUsers(this);
        recordChange("events", event.getEventId(), eventRowJson(event), "");
        recordChange("users", user.getUserId(), userRowJson(user), "");
        return "Joined event!";
    }

    // ---------- organizer controls (Subak redesign) ----------

    // Changes the reward of an open event. Only an organizer who manages
    // the event may do it (its own organizer, or any organizer for an older
    // event with no recorded organizer). Returns null when the user or the
    // event is unknown or the points are out of range.
    public String setEventPoints(String userId, String eventId, int rewardPoints)
            throws UnauthorizedAccessException, EventClosedException {
        User user = findUserById(userId);
        CleanupEvent event = findEventById(eventId);
        if (user == null || event == null) {
            return null;
        }
        if (!user.canCreateEvent() || !event.isManagedBy(user.getUserId())) {
            throw new UnauthorizedAccessException(
                    "Only this event's organizer can change its points");
        }
        if (event.isCompleted()) {
            throw new EventClosedException("This event is already completed");
        }
        if (rewardPoints < 0 || rewardPoints > MAX_EVENT_POINTS) {
            return null;
        }
        event.setRewardPoints(rewardPoints);
        fileManager.saveEvents(this);
        recordChange("events", event.getEventId(), eventRowJson(event), "");
        return "Event points set to " + rewardPoints;
    }

    // Marks the event completed and pays its reward to every participant,
    // exactly once. Returns "paidCount|rewardPoints", or null when the
    // user or the event is unknown.
    public String completeEvent(String userId, String eventId)
            throws UnauthorizedAccessException, EventClosedException {
        User user = findUserById(userId);
        CleanupEvent event = findEventById(eventId);
        if (user == null || event == null) {
            return null;
        }
        if (!user.canCreateEvent() || !event.isManagedBy(user.getUserId())) {
            throw new UnauthorizedAccessException(
                    "Only this event's organizer can complete it");
        }
        if (event.isCompleted()) {
            throw new EventClosedException("This event is already completed");
        }
        event.markCompleted();
        int paid = 0;
        for (int i = 0; i < event.getParticipantCount(); i++) {
            User participant = findUserById(event.getParticipantAt(i));
            if (participant != null) {
                awardPoints(participant, event.getRewardPoints());
                paid++;
            }
        }
        fileManager.saveEvents(this);
        fileManager.saveUsers(this);
        recordChange("events", event.getEventId(), eventRowJson(event), "");
        for (int i = 0; i < event.getParticipantCount(); i++) {
            User participant = findUserById(event.getParticipantAt(i));
            if (participant != null) {
                recordChange("users", participant.getUserId(), userRowJson(participant), "");
            }
        }
        return paid + "|" + event.getRewardPoints();
    }

    private CleanupEvent findEventById(String eventId) {
        if (eventId == null) {
            return null;
        }
        for (int i = 0; i < eventCount; i++) {
            if (events[i].getEventId().equals(eventId)) {
                return events[i];
            }
        }
        return null;
    }

    // ---------- trash logs ----------

    // Returns "points|Level X|Badge|StreakDays|Multiplier", or null when the
    // user is missing (caller maps to ERROR|NotFound). Throws
    // InvalidTrashInputException for weightKg <= 0.0 or > 500.0.
    // Base points = (int)(weightKg * 10). The day's first log lights the
    // streak, then the points are multiplied (x streak, max x5).
    public String logTrash(String userId, String eventId, String type, double weightKg)
            throws InvalidTrashInputException {
        if (weightKg <= 0.0 || weightKg > 500.0) {
            throw new InvalidTrashInputException("Weight must be > 0 and <= 500 kg");
        }
        User user = findUserById(userId);
        if (user == null) {
            return null;
        }
        // Capacity is checked BEFORE addPoints so a full log store can never
        // award points for a record that was never saved.
        if (logCount >= MAX_LOGS) {
            throw new IllegalStateException("Trash log storage is full ("
                    + MAX_LOGS + "); cannot log trash for " + userId);
        }
        String safeType = type == null || type.trim().isEmpty() ? "General" : type.trim();
        user.lightStreak(today(), yesterday());
        int points = awardPoints(user, (int) (weightKg * 10));
        TrashLog log = new TrashLog(nextLogId(), userId, eventId, safeType, weightKg, points);
        logs[logCount] = log;
        logCount++;
        fileManager.saveLogs(this);
        fileManager.saveUsers(this);
        recordChange("trash_logs", log.getLogId(), logRowJson(log), "");
        recordChange("users", user.getUserId(), userRowJson(user), "");
        return points + "|Level " + user.getLevel() + "|" + user.getBadgeName()
                + "|" + user.getStreakDays() + "|" + user.getPointsMultiplier(today());
    }

    // ---------- daily streak ----------

    // Streak days follow Bali / Malaysia time (UTC+8) so "today" is the same
    // for every volunteer, whatever the server's own time zone is.
    private static final java.time.ZoneOffset STREAK_ZONE = java.time.ZoneOffset.ofHours(8);
    private String fixedToday = null;     // test hook: pretend today is this date

    // SmokeTest only: pins "today" (yyyy-MM-dd) so a streak over several
    // days can be checked; null goes back to the real clock.
    public void setTodayForTest(String isoDate) {
        fixedToday = isoDate;
    }

    private java.time.LocalDate todayDate() {
        if (fixedToday != null) {
            return java.time.LocalDate.parse(fixedToday);
        }
        return java.time.LocalDate.now(STREAK_ZONE);
    }

    String today() { return todayDate().toString(); }
    String yesterday() { return todayDate().minusDays(1).toString(); }

    // Every point award goes through here so the day's streak multiplier
    // applies to all of them (trash logs, joins, hosting, verified
    // reports, completed events). Returns the points actually given.
    private int awardPoints(User user, int basePoints) {
        int points = basePoints * user.getPointsMultiplier(today());
        user.addPoints(points);
        return points;
    }

    // Streak as the profile shows it: "StreakDays|Multiplier|LitToday".
    // StreakDays is 0 once a day was missed; Multiplier is today's (x1
    // until today's first trash log); LitToday is YES or NO.
    public String getStreakText(User user) {
        String today = today();
        return user.getCurrentStreak(today, yesterday()) + "|"
                + user.getPointsMultiplier(today) + "|"
                + (user.isStreakLitOn(today) ? "YES" : "NO");
    }

    // ---------- proof photos (local store + optional cloud upload) ----------

    // Saves the photo locally (as before) and, when the sync layer is
    // online, mirrors it into the Supabase photos bucket. An offline or
    // failed upload never blocks the local save - recordChange journals
    // the photo for the next reconnect.
    public String storeSpotPhoto(byte[] bytes, String spotId) {
        String fileName = fileManager.storePhoto(bytes, spotId);
        if (fileName != null) {
            recordChange("photos", fileName, "", fileName);
        }
        return fileName;
    }

    // Local file first (offline path); on a miss, the cloud copy is
    // downloaded and cached back into data/photos/ so the next read is
    // local. Returns null when the photo exists nowhere.
    public byte[] readSpotPhoto(String fileName) {
        byte[] local = fileManager.readPhoto(fileName);
        if (local != null || sync == null || !sync.isOnline()) {
            return local;
        }
        byte[] cloud = downloadCloudPhoto(fileName);
        if (cloud == null) {
            return null;
        }
        fileManager.writePhotoBytes(fileName, cloud);   // cache for next time
        return cloud;
    }

    public boolean hasSpotPhoto(String fileName) {
        return fileManager.hasPhoto(fileName);
    }

    // ---------- profile picture ----------

    // Sets (or, with "", clears) a user's profile picture. The photo must
    // already be stored in data/photos/ AND have been uploaded by this same
    // user (stored names start with "<UserID>_"), so nobody can borrow
    // another person's picture. Returns false for an unknown user or a
    // photo that fails either check.
    public boolean setUserAvatar(String userId, String photoName) {
        User user = findUserById(userId);
        if (user == null) {
            return false;
        }
        String name = photoName == null ? "" : photoName.trim();
        if (!name.isEmpty()) {
            if (!name.startsWith(user.getUserId() + "_") || !fileManager.hasPhoto(name)) {
                return false;
            }
        }
        user.setAvatarPhoto(name);
        fileManager.saveUsers(this);
        recordChange("users", user.getUserId(), userRowJson(user), "");
        return true;
    }

    // ---------- event posters ----------

    // Sets (or clears, with "") an event's cover poster. Only the event's
    // organizer may, and the photo must be one they uploaded through
    // POST /api/photo (file name starts with their user ID). Returns null
    // on success, or the error message.
    public String setEventPoster(String userId, String eventId, String photoName)
            throws UnauthorizedAccessException {
        User user = findUserById(userId);
        CleanupEvent event = findEventById(eventId);
        if (user == null || event == null) {
            return "Event not found";
        }
        if (!user.canCreateEvent() || !event.isManagedBy(user.getUserId())) {
            throw new UnauthorizedAccessException(
                    "Only this event's organizer can change its poster");
        }
        String name = photoName == null ? "" : photoName.trim();
        if (!name.isEmpty() && !isOwnPhoto(user, name)) {
            return "That photo is not one of your uploads";
        }
        event.setPosterPhoto(name);
        fileManager.saveEvents(this);
        recordChange("events", event.getEventId(), eventRowJson(event), "");
        return null;
    }

    private boolean isOwnPhoto(User user, String name) {
        return name.startsWith(user.getUserId() + "_") && fileManager.hasPhoto(name)
                && name.indexOf('|') < 0;
    }

    // ---------- favorite events ----------
    // Plain parallel arrays (no collections): favUsers[i] liked favEvents[i].
    // Saved to data/favorites.txt; stays on this computer (not synced).
    private static final int MAX_FAVORITES = 1000;
    private String[] favUsers = new String[MAX_FAVORITES];
    private String[] favEvents = new String[MAX_FAVORITES];
    private int favoriteCount = 0;

    public int getFavoriteCount() { return favoriteCount; }
    public String getFavoriteLineAt(int i) { return favUsers[i] + "|" + favEvents[i]; }

    // FileManager calls this for each line of favorites.txt.
    public void addLoadedFavorite(String userId, String eventId) {
        if (userId == null || eventId == null || userId.trim().isEmpty()
                || eventId.trim().isEmpty() || favoriteCount >= MAX_FAVORITES) {
            return;
        }
        if (findFavorite(userId.trim(), eventId.trim()) >= 0) {
            return;
        }
        favUsers[favoriteCount] = userId.trim();
        favEvents[favoriteCount] = eventId.trim();
        favoriteCount++;
    }

    private int findFavorite(String userId, String eventId) {
        for (int i = 0; i < favoriteCount; i++) {
            if (favUsers[i].equalsIgnoreCase(userId) && favEvents[i].equalsIgnoreCase(eventId)) {
                return i;
            }
        }
        return -1;
    }

    // Adds or removes one favorite. Returns "ADDED" / "REMOVED", or null
    // when the event does not exist.
    public String setFavorite(String userId, String eventId, boolean on) {
        CleanupEvent event = findEventById(eventId);
        if (event == null || findUserById(userId) == null) {
            return null;
        }
        int at = findFavorite(userId, event.getEventId());
        if (on && at < 0) {
            if (favoriteCount >= MAX_FAVORITES) {
                throw new IllegalStateException("Favorite storage is full ("
                        + MAX_FAVORITES + ")");
            }
            favUsers[favoriteCount] = userId;
            favEvents[favoriteCount] = event.getEventId();
            favoriteCount++;
            fileManager.saveFavorites(this);
        } else if (!on && at >= 0) {
            for (int i = at; i < favoriteCount - 1; i++) {   // left-shift
                favUsers[i] = favUsers[i + 1];
                favEvents[i] = favEvents[i + 1];
            }
            favoriteCount--;
            favUsers[favoriteCount] = null;
            favEvents[favoriteCount] = null;
            fileManager.saveFavorites(this);
        }
        return on ? "ADDED" : "REMOVED";
    }

    // This user's favorite event IDs as "E001,E003", or "NONE".
    public String getFavoritesCsv(String userId) {
        String result = "";
        for (int i = 0; i < favoriteCount; i++) {
            if (favUsers[i].equalsIgnoreCase(userId)) {
                result += (result.isEmpty() ? "" : ",") + favEvents[i];
            }
        }
        return result.isEmpty() ? "NONE" : result;
    }

    // ---------- summary report ----------

    // Builds totals + top volunteers and writes data/cleanup_report.txt.
    public String generateSummaryReport() {
        double totalKg = 0.0;
        int cleanedSpots = 0;
        for (int i = 0; i < logCount; i++) {
            totalKg += logs[i].getWeightKg();
        }
        for (int i = 0; i < spotCount; i++) {
            if ("DIRTY".equals(spots[i].getSpotType())
                    && "CLEANED".equals(((DirtySpot) spots[i]).getStatus())) {
                cleanedSpots++;
            }
        }
        User top = null;
        for (int i = 0; i < userCount; i++) {
            if (top == null || users[i].getPoints() > top.getPoints()) {
                top = users[i];
            }
        }
        String report = "Total trash collected: " + totalKg + " kg"
                + "\nCleaned spots: " + cleanedSpots
                + "\nTop volunteer: " + (top == null ? "None" : top.getName() + " ("
                        + top.getPoints() + " pts)");
        fileManager.writeSummaryReport(report);
        return report;
    }
}
