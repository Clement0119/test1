// ==================== 2. LocalVolunteer.java ====================
// Written by Member 1 (Data Model Architect).
// A Bali resident who reports dirty spots. Inherits everything from User
// and only overrides the role code and its own bonus-point rule.
public class LocalVolunteer extends User {
    // Constructor simply forwards the data to the parent constructor (Ch.9).
    public LocalVolunteer(String userId, String name, int points) {
        super(userId, name, points);  // calls User(...) so shared fields are set up
    }

    // Every user must state its role code; this one is "LOCAL".
    @Override
    public String getRole() { return "LOCAL"; }

    // A LocalVolunteer earns a +15 bonus only when a report is verified.
    @Override
    public int calculateBonusPoints(String action) {
        if (action.equals("REPORT_VERIFIED")) {
            return 15;
        }
        return 0;  // any other action gives no bonus for this role
    }
}
