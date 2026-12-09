// ==================== 10. TrashLog.java ====================
// Written by Member 1 (Data Model Architect).
// One record of collected trash: who logged it, in which event,
// what kind of trash, how heavy, and how many points it was worth.
public class TrashLog {
    // Fields describing a single trash entry.
    private String logId;       // unique ID, e.g. "L001"
    private String userId;      // who collected the trash
    private String eventId;     // during which event (or "NONE")
    private String trashType;   // e.g. "Plastic"
    private double weightKg;    // weight in kilograms (decimal number)
    private int pointsEarned;   // eco points awarded for this log

    // Simple parameterised constructor: a trash log never changes
    // after creation, so there are no setters.
    public TrashLog(String logId, String userId, String eventId, String trashType, double weightKg, int pointsEarned) {
        this.logId = logId;
        this.userId = userId;
        this.eventId = eventId;
        this.trashType = trashType;
        this.weightKg = weightKg;
        this.pointsEarned = pointsEarned;
    }

    // ---- Getters for all fields ----
    public String getLogId() { return logId; }
    public String getUserId() { return userId; }
    public String getEventId() { return eventId; }
    public String getTrashType() { return trashType; }
    public double getWeightKg() { return weightKg; }
    public int getPointsEarned() { return pointsEarned; }

    // One pipe-separated line for trash_logs.txt.
    public String toFileString() {
        return logId + "|" + userId + "|" + eventId + "|" + trashType + "|" + weightKg + "|" + pointsEarned;
    }

    // Sync layer timestamp: when this row was last changed (cloud copy's
    // updated_at). NOT written to logs.txt - the file format is frozen;
    // EPOCH means "loaded from file, never synced".
    private java.time.Instant updatedAt = java.time.Instant.EPOCH;

    public java.time.Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(java.time.Instant updatedAt) {
        this.updatedAt = updatedAt == null ? java.time.Instant.EPOCH : updatedAt;
    }
}
