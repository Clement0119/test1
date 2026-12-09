// ==================== Main.java ====================
// Written by Member 3 (AI, HTTP Bridge, CLI). Entry point of the Java backend.
// Run from the project root:  java -cp backend/out Main
//   1. FileManager + BaliEcoManager reload all data from data/*.txt
//   2. AIHelper is created for the AI Waste Sorter (reads config.txt)
//   3. ApiServer opens http://localhost:8080 for the web app
//   4. ConsoleMenu shows the Scanner text menu in this window
// Choosing "Exit" in the text menu also stops the server.
public class Main {
    public static void main(String[] args) {
        FileManager fileManager = new FileManager();
        BaliEcoManager manager = new BaliEcoManager(fileManager);
        AIHelper aiHelper = new AIHelper(fileManager);

        // Cloud sync (optional): attaches only when config.txt carries
        // SUPABASE_URL + SUPABASE_ANON_KEY; otherwise DISABLED (purely
        // file-based, exactly the original behaviour).
        SyncManager sync = SyncManager.attach(manager, fileManager);
        if (sync.isEnabled()) {
            sync.startHeartbeat();
            System.out.println("Supabase cloud sync enabled (heartbeat every 5 s).");
        }

        ApiServer apiServer = new ApiServer(manager, aiHelper);
        apiServer.setSyncManager(sync);
        boolean serverRunning = false;
        try {
            apiServer.start();
            serverRunning = true;
            System.out.println("Open http://localhost:8080/ in a browser. Keep this window open while using the app.");
        } catch (java.io.IOException e) {
            // e.g. port 8080 already used by another copy of Main.
            // The console menu still works without the server.
            System.out.println("[!] Could not start the server on port " + ApiServer.PORT
                    + " (" + e.getMessage() + "). Text menu only.");
        }

        ConsoleMenu menu = new ConsoleMenu(manager, aiHelper);
        menu.run();

        if (menu.isInputClosed() && serverRunning) {
            // Started without a usable keyboard (e.g. from a script):
            // keep serving the web app until the window is closed / Ctrl+C.
            System.out.println("Server keeps running for the web app. Press Ctrl+C to stop.");
            return;
        }
        if (serverRunning) {
            apiServer.stop();
        }
        System.exit(0);
    }
}
