package exceptions;

// ==================== SupabaseUnavailableException.java ====================
// Thrown by SupabaseClient when the cloud is unreachable or answers with
// an error. The SyncManager catches it and queues the change in the local
// journal instead, so it never reaches the user as a crash.
public class SupabaseUnavailableException extends Exception {
    public SupabaseUnavailableException(String message) {
        super(message);
    }

    public SupabaseUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
