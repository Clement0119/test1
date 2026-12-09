// ==================== 3. TouristVolunteer.java ====================
// Written by Member 1 (Data Model Architect).
// A visitor who joins cleanup events while holidaying in Bali.
public class TouristVolunteer extends User {
    // Constructor forwards the shared data to the parent constructor.
    public TouristVolunteer(String userId, String name, int points) {
        super(userId, name, points);
    }

    // Role code for tourists is "TOURIST".
    @Override
    public String getRole() { return "TOURIST"; }

    // A TouristVolunteer earns a +20 bonus only when joining an event.
    @Override
    public int calculateBonusPoints(String action) {
        if (action.equals("JOIN_EVENT")) {
            return 20;
        }
        return 0;  // no bonus for other actions
    }
}
