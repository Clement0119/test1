// ==================== 9. CleanupEvent.java ====================
// Written by Member 1 (Data Model Architect).
// A group cleanup event (e.g. "Beach cleanup at Kuta"). Participants
// are stored in a PLAIN fixed-size array with a separate counter,
// exactly as taught in WIX1002 Ch.5 (no ArrayList allowed).
//
// An event also has a location so the map can show where the meeting
// point is; 0,0 means "no location picked".
public class CleanupEvent {
    // Basic event information.
    private String eventId;        // unique ID, e.g. "E001"
    private String title;          // e.g. "Kuta Beach Cleanup"
    private String category;       // e.g. "Beach"
    private String date;           // e.g. "2026-12-04"
    private int maxCapacity;       // maximum number of participants
    private double latitude;       // meeting point (-90..90)
    private double longitude;      // meeting point (-180..180)
    // Plain array + counter (Ch.5): the array is created at full size,
    // participantCount records how many slots are actually used.
    private String[] participantIds;
    private int participantCount;
    // Reward set by the organizer (Subak redesign): the points every
    // participant earns when the organizer marks the event complete.
    // organizerId is "" for events created before this field existed;
    // completed flips to true exactly once (the points are paid once).
    private int rewardPoints;
    private String organizerId;
    private boolean completed;
    // Cover poster (field 13): file name of an uploaded photo in
    // data/photos/, or "" when the organizer added none (the web app
    // then shows the category's pixel scene).
    private String posterPhoto;

    // Constructor sets the event info and creates an EMPTY
    // participant array sized to the maximum capacity. Location
    // parameters come after maxCapacity so the earlier parameters keep
    // their positions for every existing caller; an invalid pair is
    // normalised to (0,0) = unknown meeting point.
    public CleanupEvent(String eventId, String title, String category, String date,
                        int maxCapacity, double latitude, double longitude) {
        this.eventId = eventId;
        this.title = title;
        this.category = category;
        this.date = date;
        this.maxCapacity = maxCapacity;
        this.participantIds = new String[maxCapacity];  // fixed-size plain array
        this.participantCount = 0;                      // nobody has joined yet
        this.rewardPoints = 0;
        this.organizerId = "";
        this.completed = false;
        this.posterPhoto = "";
        if (BaliSpot.isValidCoordinate(latitude, longitude)) {
            this.latitude = latitude;
            this.longitude = longitude;
        } else {
            this.latitude = 0.0;
            this.longitude = 0.0;
        }
    }

    // ---- Getters for the event fields ----
    public String getEventId() { return eventId; }
    public String getTitle() { return title; }
    public String getCategory() { return category; }
    public String getDate() { return date; }
    public int getMaxCapacity() { return maxCapacity; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public int getParticipantCount() { return participantCount; }
    public boolean hasLocation() { return BaliSpot.isValidCoordinate(latitude, longitude); }
    public int getRewardPoints() { return rewardPoints; }
    public String getOrganizerId() { return organizerId; }
    public boolean isCompleted() { return completed; }

    // ---- Reward / organizer / completion (Subak redesign) ----
    // Range and permission rules live in Member 2's BaliEcoManager; these
    // setters only store what the manager already validated. A negative
    // value is stored as 0 so a bad caller can never take points away.
    public void setRewardPoints(int points) { this.rewardPoints = Math.max(0, points); }
    public void setOrganizerId(String organizerId) {
        this.organizerId = organizerId == null ? "" : organizerId;
    }
    public void markCompleted() { this.completed = true; }

    // Poster file name; '|' or line breaks are refused so the value can
    // never corrupt the pipe-delimited events.txt line. "NONE" means none.
    public String getPosterPhoto() { return posterPhoto; }
    public void setPosterPhoto(String posterPhoto) {
        String value = posterPhoto == null ? "" : posterPhoto.trim();
        if ("NONE".equals(value) || value.indexOf('|') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            value = "";
        }
        this.posterPhoto = value;
    }

    // True when this user may manage the event: its own organizer, or any
    // organizer for an older event whose organizer was never recorded.
    public boolean isManagedBy(String userId) {
        return organizerId.isEmpty() || organizerId.equalsIgnoreCase(userId);
    }

    // Participant at a position in the used part of the array (0-based),
    // so the manager can pay each participant without a Java collection.
    public String getParticipantAt(int index) {
        if (index < 0 || index >= participantCount) {
            return null;
        }
        return participantIds[index];
    }

    // Loops through only the USED part of the array and checks
    // (case-insensitively) whether this user already joined.
    public boolean hasParticipant(String userId) {
        for (int i = 0; i < participantCount; i++) {      // standard for loop (Ch.5)
            if (participantIds[i].equalsIgnoreCase(userId)) {
                return true;   // found the user in the list
            }
        }
        return false;          // finished the loop without finding them
    }

    // The event is full when used slots reach the capacity.
    public boolean isFull() {
        return participantCount >= maxCapacity;
    }

    // Adds a participant ONLY if there is space and no duplicate.
    // Silently does nothing otherwise (Member 2 checks those rules
    // first and throws the proper exceptions before calling this).
    public void addParticipant(String userId) {
        if (!isFull() && !hasParticipant(userId)) {
            participantIds[participantCount] = userId;  // place user in next free slot
            participantCount++;                          // one more slot now used
        }
    }

    // Sync merge support: rebuild the whole row from a remote copy.
    // clearParticipants empties the used slots so the csv replay
    // (addParticipant) starts from a clean array.
    public void clearParticipants() {
        for (int i = 0; i < participantCount; i++) {
            participantIds[i] = null;
        }
        participantCount = 0;
    }

    public void setTitle(String title) { this.title = title == null ? "" : title; }
    public void setCategory(String category) { this.category = category == null ? "" : category; }
    public void setDate(String date) { this.date = date == null ? "" : date; }
    public void setMaxCapacity(int maxCapacity) {
        // A merged row must never shrink below the used participant slots.
        this.maxCapacity = Math.max(maxCapacity, participantCount);
    }
    public void setLatitude(double latitude) { this.latitude = latitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }

    // Joins all participant IDs into one comma-separated string
    // using plain string concatenation "+" (Ch.2). Returns "NONE"
    // when the event has no participants yet, so the saved line
    // always has the same number of fields.
    public String getParticipantsCsv() {
        if (participantCount == 0) {
            return "NONE";
        }
        String joined = "";
        for (int i = 0; i < participantCount; i++) {
            joined = joined + participantIds[i];       // append the current id
            if (i < participantCount - 1) {            // not the last one?
                joined = joined + ",";                 // append a comma after it
            }
        }
        return joined;
    }

    // One pipe-separated line for events.txt:
    //   EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|OrganizerID|Status|Poster
    // (13 fields; Poster is "NONE" when the event has no cover poster).
    // MaxCap stays field 4 and Count field 5 because the web
    // events page reads seats from those exact positions; coordinates and
    // the three reward fields are APPENDED at the very end only, so old
    // 7- and 9-field lines still load. OrganizerID is "NONE" when unknown,
    // Status is OPEN or COMPLETED.
    public String toFileString() {
        return eventId + "|" + title + "|" + category + "|" + date + "|"
                + maxCapacity + "|" + participantCount + "|" + getParticipantsCsv()
                + "|" + coord(latitude) + "|" + coord(longitude)
                + "|" + rewardPoints + "|" + (organizerId.isEmpty() ? "NONE" : organizerId)
                + "|" + (completed ? "COMPLETED" : "OPEN")
                + "|" + (posterPhoto.isEmpty() ? "NONE" : posterPhoto);
    }

    // Six-decimal text for one coordinate value, e.g. -8.718000.
    // Locale.US keeps the decimal point a "." on every machine so the
    // pipe-delimited line always parses back with Double.parseDouble.
    private String coord(double value) {
        return String.format(java.util.Locale.US, "%.6f", value);
    }

    // Sync layer timestamp: when this row was last changed (cloud copy's
    // updated_at). NOT written to events.txt - the file format is frozen;
    // EPOCH means "loaded from file, never synced".
    private java.time.Instant updatedAt = java.time.Instant.EPOCH;

    public java.time.Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(java.time.Instant updatedAt) {
        this.updatedAt = updatedAt == null ? java.time.Instant.EPOCH : updatedAt;
    }
}
