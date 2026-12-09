// ==================== 6. BaliSpot.java ====================
// Written by Member 1 (Data Model Architect).
// BaliSpot is the ABSTRACT parent class for every location on the map.
// Its two concrete subclasses are BinSpot (a recycling bin) and
// DirtySpot (a place that was reported as dirty).
//
// Every spot carries its own latitude/longitude so the map can show the
// same pin to every user. 0,0 means "location unknown" (old data files
// written before coordinates existed load as 0,0 and the GUI then falls
// back to the area name).
public abstract class BaliSpot {
    // Encapsulated fields shared by every spot.
    private String spotId;      // unique ID, e.g. "S001"
    private String areaName;    // e.g. "Kuta Beach"
    private String description; // free text about this place
    private double latitude;    // -90..90  (Bali is about -8.7)
    private double longitude;   // -180..180 (Bali is about 115.2)

    // Parameterised constructor with the "this" keyword (Ch.8).
    // An invalid pair (e.g. 0,0 or 999) is normalised to 0,0 = unknown,
    // so a bad GPS reading can never put a pin in the wrong ocean.
    public BaliSpot(String spotId, String areaName, String description,
                    double latitude, double longitude) {
        this.spotId = spotId;
        this.areaName = areaName;
        this.description = description;
        if (isValidCoordinate(latitude, longitude)) {
            this.latitude = latitude;
            this.longitude = longitude;
        } else {
            this.latitude = 0.0;
            this.longitude = 0.0;
        }
    }

    // ---- Getters for the private fields ----
    public String getSpotId() { return spotId; }
    public String getAreaName() { return areaName; }
    public String getDescription() { return description; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }

    // ---- Setters: only area name, description and location may change ----
    public void setAreaName(String areaName) { this.areaName = areaName; }
    public void setDescription(String description) { this.description = description; }
    public void setLatitude(double latitude) { this.latitude = latitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }

    // True when this spot has a real map position (a (0,0) pair, NaN, an
    // out-of-range pair all count as "unknown" and must never be pinned).
    public boolean hasLocation() {
        return isValidCoordinate(latitude, longitude);
    }

    // A coordinate pair is usable only when both numbers are finite, inside
    // the real-world range, and not the 0,0 placeholder.
    public static boolean isValidCoordinate(double lat, double lng) {
        if (Double.isNaN(lat) || Double.isNaN(lng)
                || Double.isInfinite(lat) || Double.isInfinite(lng)) {
            return false;
        }
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            return false;
        }
        return !(lat == 0.0 && lng == 0.0);
    }

    // Coordinates are written with 6 decimals and a forced '.' so a machine
    // with comma decimal separators still writes a file everyone can read.
    protected String coord(double value) {
        return String.format(java.util.Locale.US, "%.6f", value);
    }

    // Sync layer timestamp: when this row was last changed (cloud copy's
    // updated_at). NOT written to spots.txt - the file format is frozen;
    // EPOCH means "loaded from file, never synced", which always loses
    // to a remote timestamp in last-write-wins.
    private java.time.Instant updatedAt = java.time.Instant.EPOCH;

    public java.time.Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(java.time.Instant updatedAt) {
        this.updatedAt = updatedAt == null ? java.time.Instant.EPOCH : updatedAt;
    }

    // Abstract methods: every subclass must state what kind of spot
    // it is, how to summarise its status on screen, and how to save
    // itself into spots.txt.
    public abstract String getSpotType();
    public abstract String getStatusSummary();
    public abstract String toFileString();
}
