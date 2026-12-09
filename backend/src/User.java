// ==================== 1. User.java ====================
// Written by Member 1 (Data Model Architect).
// User is the ABSTRACT parent class for all four user roles:
// LocalVolunteer, TouristVolunteer, Organizer and GovEmployee.
// It stores the shared data (id, name, points, level) and shared behaviour
// (addPoints, getBadgeName, toFileString) that every user inherits.
public abstract class User {
    // Encapsulated fields (WIX1002 Ch.8): private so outsiders
    // must go through getters/methods instead of touching the data directly.
    private String userId;   // unique ID, e.g. "U001"
    private String name;     // display name of the user
    private int points;      // eco points earned by doing good actions
    private int level;       // level = (points / 100) + 1, auto-recalculated

    // Login credentials (public-auth hardening). Both are plain hex strings
    // produced by Member 2's PasswordUtil (SecureRandom salt + SHA-256 hash);
    // this class only stores them, it never hashes anything itself. Empty
    // strings mean "no password set yet" - legacy users before the migration.
    // Hex contains only 0-9a-f, so the pipe-delimited file format stays safe.
    private String passwordSalt;
    private String passwordHash;

    // Profile picture: the file name of a photo in data/photos/ (uploaded
    // through POST /api/photo), or "" for the default pixel avatar.
    private String avatarPhoto;

    // Daily streak (fields 9-10): how many days in a row this user has
    // logged trash, and the last such day as "yyyy-MM-dd" ("" = never).
    // The manager passes today's date in, so this class never reads a clock.
    private int streakDays;
    private String lastStreakDate;

    // Points earned on a streak day are multiplied by the streak length,
    // up to this cap (day 5 and beyond = x5).
    public static final int MAX_STREAK_MULTIPLIER = 5;

    // Parameterised constructor with the "this" keyword (WIX1002 Ch.8).
    // Level is derived immediately from the starting points. Used by the
    // four subclasses and by registration: a brand-new user has no stored
    // credentials yet (Member 2's registerUser sets them right after).
    public User(String userId, String name, int points) {
        this.userId = userId;             // "this.userId" = the field, "userId" = the parameter
        this.name = name;
        this.points = points;
        this.level = (points / 100) + 1;  // integer division: 250 points -> level 3
        this.passwordSalt = "";
        this.passwordHash = "";
        this.avatarPhoto = "";
        this.streakDays = 0;
        this.lastStreakDate = "";
    }

    // Overloaded constructor (WIX1002 Ch.8: constructor overloading) so
    // FileManager can rebuild a user from users.txt WITH stored credentials
    // (7-field line) or without (old 5-field line: pass "" for both).
    // overloading, not overriding - same class, different parameter lists.
    public User(String userId, String name, int points,
            String passwordSalt, String passwordHash) {
        this(userId, name, points);       // reuse the shorter constructor
        setPasswordCredentials(passwordSalt, passwordHash);
    }

    // ---- Getters: read-only access to the private fields ----
    public String getUserId() { return userId; }
    public String getName() { return name; }
    public int getPoints() { return points; }
    public int getLevel() { return level; }

    // ---- Login credentials ----

    // Stores the salt + hash pair. Member 2 calls this when registering a
    // user or when a legacy user sets their password on first login
    // (self-service migration). null is normalised to "" so toFileString()
    // never prints "null" into users.txt.
    public void setPasswordCredentials(String passwordSalt, String passwordHash) {
        this.passwordSalt = passwordSalt == null ? "" : passwordSalt;
        this.passwordHash = passwordHash == null ? "" : passwordHash;
    }

    // ---- Profile picture ----
    // null is normalised to "" and '|' or line breaks are refused, so the
    // value can never corrupt the pipe-delimited users.txt line.
    public String getAvatarPhoto() { return avatarPhoto; }

    public void setAvatarPhoto(String avatarPhoto) {
        String value = avatarPhoto == null ? "" : avatarPhoto.trim();
        if (value.indexOf('|') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            value = "";
        }
        this.avatarPhoto = value;
    }

    // ---- Daily streak ----
    public int getStreakDays() { return streakDays; }
    public String getLastStreakDate() { return lastStreakDate; }

    // Stores a saved or synced streak. A negative count becomes 0 and a
    // date that is not yyyy-MM-dd becomes "" so users.txt stays clean.
    public void setStreak(int days, String lastDate) {
        String date = lastDate == null ? "" : lastDate.trim();
        if (!isIsoDate(date)) {
            date = "";
        }
        this.streakDays = date.isEmpty() ? 0 : Math.max(0, days);
        this.lastStreakDate = date;
    }

    // Streak as seen today: still alive when the last trash day was today
    // or yesterday, otherwise broken (0).
    public int getCurrentStreak(String today, String yesterday) {
        if (lastStreakDate.equals(today) || lastStreakDate.equals(yesterday)) {
            return streakDays;
        }
        return 0;
    }

    public boolean isStreakLitOn(String today) {
        return lastStreakDate.equals(today) && streakDays > 0;
    }

    // Multiplier for points earned today: the streak length (capped) once
    // today's fire is lit by a trash log, otherwise x1.
    public int getPointsMultiplier(String today) {
        if (!isStreakLitOn(today)) {
            return 1;
        }
        return Math.min(streakDays, MAX_STREAK_MULTIPLIER);
    }

    // Called on every trash log. The first log of a day lights that day's
    // fire: +1 if yesterday was lit, otherwise the streak restarts at 1.
    // Later logs on the same day change nothing.
    public void lightStreak(String today, String yesterday) {
        if (lastStreakDate.equals(today)) {
            return;
        }
        if (lastStreakDate.equals(yesterday)) {
            streakDays = streakDays + 1;
        } else {
            streakDays = 1;
        }
        lastStreakDate = today;
    }

    private static boolean isIsoDate(String text) {
        if (text.length() != 10 || text.charAt(4) != '-' || text.charAt(7) != '-') {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (i != 4 && i != 7 && !Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public String getPasswordSalt() { return passwordSalt; }
    public String getPasswordHash() { return passwordHash; }

    // False while the account still has no password (pre-migration legacy
    // account). Member 2's authenticate() uses this to tell "needs the
    // first-login password setup" apart from "wrong password".
    public boolean hasPassword() {
        return !passwordSalt.isEmpty() && !passwordHash.isEmpty();
    }

    // Adds eco points and automatically refreshes the level.
    public void addPoints(int pts) {
        this.points += pts;               // e.g. 120 + 50 = 170
        this.level = (this.points / 100) + 1;  // 170 points -> level 2
    }

    // Sync merge setters: overwrite the whole row from a remote copy.
    // Level is recomputed by addPoints so it never drifts out of sync.
    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    public void setPoints(int points) {
        this.points = points;
        this.level = (points / 100) + 1;
    }

    // Returns a badge title depending on the total points.
    public String getBadgeName() {
        if (points >= 300) {
            return "Knight of Bali";      // highest badge
        } else if (points >= 150) {
            return "Beach Guardian";      // middle badge
        } else {
            return "Bali Scout";          // starter badge
        }
    }

    // ---- Tiers (Subak redesign) ----
    // Five Bali-themed tiers decided from the level, so every frontend
    // shows the same tier without computing it. Each tier has a planned
    // partner reward (real partners not yet confirmed).
    //   1 Canang       Lv 1-2   digital volunteer certificate
    //   2 Penjor       Lv 3-4   priority sign-up for full events
    //   3 Subak        Lv 5-7   partner cafe and merch discount
    //   4 Barong       Lv 8-10  free entry to a partner cultural site
    //   5 Naga Basuki  Lv 11+   invited to host events, public recognition
    public static final String[] TIER_NAMES =
            {"Canang", "Penjor", "Subak", "Barong", "Naga Basuki"};
    public static final int[] TIER_MIN_LEVEL = {1, 3, 5, 8, 11};
    public static final String[] TIER_MEANINGS = {
        "The daily palm-leaf offering - every clean-up starts with a small gift",
        "The bamboo pole raised for Galungan - you stand out in your village",
        "The rice-terrace water co-op - you keep the island working together",
        "The protector spirit of the barong dance - you guard the island",
        "The dragon guardian of Besakih - the island's highest protector"
    };
    public static final String[] TIER_REWARDS = {
        "Digital volunteer certificate",
        "Priority sign-up for full events",
        "Partner cafe and merch discount",
        "Free entry to a partner cultural site",
        "Invited to host events and public recognition"
    };

    // 1-based tier number for a level (static so the leaderboard and the
    // tier list use the exact same rule).
    public static int tierForLevel(int level) {
        int tier = 1;
        for (int i = 0; i < TIER_MIN_LEVEL.length; i++) {
            if (level >= TIER_MIN_LEVEL[i]) {
                tier = i + 1;
            }
        }
        return tier;
    }

    public int getTierNumber() { return tierForLevel(level); }
    public String getTierName() { return TIER_NAMES[getTierNumber() - 1]; }

    // Permission checks. Default is "no" for ordinary users;
    // Organizer / GovEmployee override these in their subclasses.
    public boolean canCreateEvent() { return false; }
    public boolean canVerifyCleanup() { return false; }

    // Abstract methods (must be implemented by each subclass).
    // Each user role returns its own role code and its own bonus rule.
    public abstract String getRole();
    public abstract int calculateBonusPoints(String action);

    // Serialises this user into one pipe-separated line for users.txt.
    // The role code is written first so Member 2 knows which subclass
    // to rebuild when reading the file back.
    // Fields 6-7 (salt, hash) are appended at the end only: old 5-field
    // lines still load, and a user without a password writes two empty
    // trailing fields (""|"") rather than a shorter line, so Member 2's
    // split("\\|", -1) parser can always rely on the width.
    // Field 8 (avatar photo file name, "" for none) was added for the
    // profile picture; 5- and 7-field lines from older files still load.
    // Fields 9-10 (streak days, last streak date) were added for the daily
    // streak; 8-field lines load with no streak.
    public String toFileString() {
        return getRole() + "|" + userId + "|" + name + "|" + points + "|" + level
                + "|" + passwordSalt + "|" + passwordHash + "|" + avatarPhoto
                + "|" + streakDays + "|" + lastStreakDate;
    }

    // Sync layer timestamp: when this row was last changed (cloud copy's
    // updated_at). NOT written to users.txt - the file format is frozen;
    // EPOCH means "loaded from file, never synced".
    private java.time.Instant updatedAt = java.time.Instant.EPOCH;

    public java.time.Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(java.time.Instant updatedAt) {
        this.updatedAt = updatedAt == null ? java.time.Instant.EPOCH : updatedAt;
    }
}
