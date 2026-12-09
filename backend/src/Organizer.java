// ==================== 4. Organizer.java ====================
// Written by Member 1 (Data Model Architect).
// The organizer creates cleanup events, so it overrides the
// canCreateEvent() permission to return true.
public class Organizer extends User {
    // Constructor forwards the shared data to the parent constructor.
    public Organizer(String userId, String name, int points) {
        super(userId, name, points);
    }

    // Role code for organizers is "ORGANIZER".
    @Override
    public String getRole() { return "ORGANIZER"; }

    // Overriding a parent PERMISSION method: organizers are allowed
    // to create new cleanup events (default was false in User).
    @Override
    public boolean canCreateEvent() { return true; }

    // An Organizer earns a +50 bonus for hosting an event.
    @Override
    public int calculateBonusPoints(String action) {
        if (action.equals("HOST_EVENT")) {
            return 50;
        }
        return 0;  // no bonus for other actions
    }
}
