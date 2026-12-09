// ==================== 5. GovEmployee.java ====================
// Written by Member 1 (Data Model Architect).
// Government staff can verify (confirm) that a dirty spot has been
// cleaned, so this subclass overrides canVerifyCleanup() to true.
public class GovEmployee extends User {
    // Constructor forwards the shared data to the parent constructor.
    public GovEmployee(String userId, String name, int points) {
        super(userId, name, points);
    }

    // Role code for government employees is "GOV".
    @Override
    public String getRole() { return "GOV"; }

    // Overriding a parent PERMISSION method: government employees
    // are the only role allowed to verify cleanups (default was false).
    @Override
    public boolean canVerifyCleanup() { return true; }

    // A GovEmployee earns a +30 bonus for verifying a cleanup.
    @Override
    public int calculateBonusPoints(String action) {
        if (action.equals("VERIFY_CLEANUP")) {
            return 30;
        }
        return 0;  // no bonus for other actions
    }
}
