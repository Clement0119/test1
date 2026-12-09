package exceptions;

// Written by Member 3 (AI, HTTP Bridge, CLI).
// Thrown by AIHelper.ask() whenever the AI cannot answer:
//   - config.txt is missing, unreadable or has no API_KEY
//   - there is no internet connection / the request times out
//   - the AI server replies with a non-200 HTTP status
//   - the reply JSON does not contain the expected answer text
// Callers (ApiServer, ConsoleMenu) MUST catch it and show the offline
// Bali waste-sorting fallback message so the rest of the app keeps working.
public class AIServiceException extends Exception {

    // Constructor with a human-readable reason only.
    public AIServiceException(String message) {
        super(message);
    }

    // Constructor that also keeps the original low-level error
    // (e.g. an IOException from HttpURLConnection) for debugging.
    public AIServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
