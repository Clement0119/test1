import java.util.Scanner;

import exceptions.AIServiceException;
import exceptions.DuplicateJoinException;
import exceptions.EventClosedException;
import exceptions.EventFullException;
import exceptions.InvalidTrashInputException;
import exceptions.MissingEvidenceException;
import exceptions.UnauthorizedAccessException;

// ==================== ConsoleMenu.java ====================
// Written by Member 3 (AI, HTTP Bridge, CLI).
// Backup text interface using java.util.Scanner (WIX1002 requirement).
// It calls the SAME BaliEcoManager methods as the web app, and shows a
// different menu for each of the 4 user roles:
//   LOCAL / TOURIST : report dirty spots
//   ORGANIZER       : create events, generate impact report
//   GOV             : add bin spots, verify cleanups with photo evidence
// Every input is validated so a wrong key press never crashes the program.
public class ConsoleMenu {
    private BaliEcoManager manager;
    private AIHelper aiHelper;
    private Scanner scanner;
    private User currentUser;      // null = nobody logged in
    private boolean inputClosed = false;

    // Thrown internally when the keyboard input stream ends, so run()
    // can stop the menu cleanly instead of looping forever.
    private static class InputClosedSignal extends RuntimeException { }

    public ConsoleMenu(BaliEcoManager manager, AIHelper aiHelper) {
        this.manager = manager;
        this.aiHelper = aiHelper;
        this.scanner = new Scanner(System.in);
    }

    // Main loop: guest menu until the user logs in, then the role menu.
    public void run() {
        System.out.println();
        System.out.println("=============================================");
        System.out.println("   KNIGHTS OF BALI - Keep Bali Clean (CLI)   ");
        System.out.println("=============================================");
        boolean running = true;
        try {
            while (running) {
                try {
                    if (currentUser == null) {
                        running = guestMenu();
                    } else {
                        roleMenu();
                    }
                } catch (InputClosedSignal e) {
                    throw e;   // handled below: stop the menu
                } catch (RuntimeException e) {
                    // Last safety net (e.g. a storage array is full):
                    // report it and go back to the menu instead of crashing.
                    System.out.println("[!] Unexpected error: " + e.getClass().getSimpleName()
                            + " - " + e.getMessage() + ". Back to menu.");
                }
            }
            System.out.println("Terima kasih! Goodbye, Knight of Bali.");
        } catch (InputClosedSignal e) {
            inputClosed = true;
            System.out.println();
            System.out.println("[i] Keyboard input closed - text menu stopped.");
        }
    }

    // True when the menu stopped because there was no more keyboard input
    // (not because the user chose Exit). Main then keeps the server alive.
    public boolean isInputClosed() {
        return inputClosed;
    }

    // ======================= menus =======================

    // Returns false when the user chooses Exit.
    private boolean guestMenu() {
        System.out.println();
        System.out.println("---------- MAIN MENU ----------");
        System.out.println("1. Login with User ID");
        System.out.println("2. Register new user");
        System.out.println("3. View leaderboard");
        System.out.println("4. Ask AI Waste Sorter");
        System.out.println("0. Exit");
        int choice = readInt("Choose: ", 0, 4);
        switch (choice) {
            case 1: login(); break;
            case 2: register(); break;
            case 3: showLeaderboard(); break;
            case 4: askAI(); break;
            case 0: return false;
        }
        return true;
    }

    // Options 1-7 are shared by every role; 8-9 depend on the role.
    private void roleMenu() {
        String role = currentUser.getRole();
        System.out.println();
        System.out.println("---------- " + role + " MENU (" + currentUser.getName() + ") ----------");
        System.out.println("1. My profile");
        System.out.println("2. View bin & dirty spots");
        System.out.println("3. View events");
        System.out.println("4. Join an event");
        System.out.println("5. Log trash collected (kg)");
        System.out.println("6. Ask AI Waste Sorter");
        System.out.println("7. View leaderboard");
        int max = 7;
        if (role.equals("LOCAL") || role.equals("TOURIST")) {
            System.out.println("8. Report a dirty spot");
            max = 8;
        } else if (role.equals("ORGANIZER")) {
            System.out.println("8. Create a new event / campaign");
            System.out.println("9. Generate impact report");
            System.out.println("10. Set an event's reward points");
            System.out.println("11. Mark an event complete (pays the points)");
            max = 11;
        } else if (role.equals("GOV")) {
            System.out.println("8. Add official bin spot");
            System.out.println("9. Verify cleanup (upload photo proof)");
            max = 9;
        }
        System.out.println("0. Logout");

        int choice = readInt("Choose: ", 0, max);
        switch (choice) {
            case 0:
                System.out.println("Logged out.");
                currentUser = null;
                break;
            case 1: showProfile(); break;
            case 2: showSpots(); break;
            case 3: showEvents(); break;
            case 4: joinEvent(); break;
            case 5: logTrash(); break;
            case 6: askAI(); break;
            case 7: showLeaderboard(); break;
            case 8:
                if (role.equals("ORGANIZER")) createEvent();
                else if (role.equals("GOV")) addBinSpot();
                else reportDirtySpot();
                break;
            case 9:
                if (role.equals("ORGANIZER")) generateReport();
                else verifyCleanup();
                break;
            case 10: setEventPoints(); break;   // ORGANIZER only (max is 9 otherwise)
            case 11: completeEvent(); break;
        }
    }

    // ======================= guest actions =======================

    private void login() {
        String id = readText("Enter User ID (e.g. U001): ").toUpperCase();
        String password = readText("Password: ");
        User user;
        synchronized (manager) {
            user = manager.authenticate(id, password);
        }
        if (user == null) {
            // Same message for unknown ID and wrong password, matching
            // /api/login: no probing which IDs exist.
            System.out.println("[!] Invalid user ID or password.");
            return;
        }
        currentUser = user;
        System.out.println("Welcome back, " + user.getName() + " (" + user.getRole() + ")!");
    }

    private void register() {
        String name = readText("Your name: ");
        if (name.isEmpty()) {
            System.out.println("[!] Name is required.");
            return;
        }
        System.out.println("Roles: 1. Local Volunteer  2. Tourist Volunteer  "
                + "3. Event Organizer  4. Government Employee");
        int r = readInt("Choose role: ", 1, 4);
        String[] roles = {"LOCAL", "TOURIST", "ORGANIZER", "GOV"};
        String password = readText("Choose a password (at least 6 characters): ");
        User user;
        synchronized (manager) {
            user = manager.registerUser(name, roles[r - 1],
                    password.isEmpty() ? null : password);
        }
        if (user == null) {
            System.out.println("[!] Registration failed. Password must be at least "
                    + "6 characters.");
            return;
        }
        currentUser = user;
        System.out.println("Registered! Your User ID is " + user.getUserId()
                + " - remember it and your password for next login.");
    }

    // ======================= shared actions =======================

    private void showProfile() {
        User u = currentUser;
        int progress = u.getPoints() % 100;
        System.out.println("Name   : " + u.getName() + "  (" + u.getUserId() + ")");
        System.out.println("Role   : " + u.getRole());
        System.out.println("Points : " + u.getPoints());
        System.out.println("Level  : " + u.getLevel() + "   [" + progressBar(progress) + "] "
                + progress + "/100 to next level");
        System.out.println("Badge  : " + u.getBadgeName());
        int tier = u.getTierNumber();
        System.out.println("Tier   : " + tier + " " + u.getTierName() + " - reward: "
                + User.TIER_REWARDS[tier - 1] + " (planned partner reward)");
    }

    private void showLeaderboard() {
        String text;
        synchronized (manager) {
            text = manager.getLeaderboard();
        }
        System.out.println("---------- TOP ECO-WARRIORS ----------");
        if (text.isEmpty()) {
            System.out.println("(no users yet)");
            return;
        }
        System.out.printf("%-5s %-20s %-10s %7s %6s  %-15s %s%n",
                "Rank", "Name", "Role", "Points", "Level", "Badge", "Tier");
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String[] f = lines[i].split("\\|", -1);   // Rank|Name|Role|Points|Level|Badge|Tier
            if (f.length >= 6) {
                System.out.printf("%-5s %-20s %-10s %7s %6s  %-15s %s%n",
                        f[0], f[1], f[2], f[3], f[4], f[5], f.length >= 7 ? f[6] : "");
            }
        }
    }

    // Prints both bin spots and dirty spots. Returns how many PENDING
    // dirty spots exist (used by the Gov verify screen).
    private int showSpots() {
        String text;
        synchronized (manager) {
            text = manager.getAllSpotsText();
        }
        if (text.isEmpty()) {
            System.out.println("(no spots yet)");
            return 0;
        }
        String[] lines = text.split("\n");
        System.out.println("---------- BIN SPOTS ----------");
        for (int i = 0; i < lines.length; i++) {
            String[] f = lines[i].split("\\|", -1);   // BIN|ID|Area|Desc|Bins|NONE
            if (f[0].equals("BIN") && f.length >= 5) {
                System.out.println(f[1] + "  " + f[2] + " - " + f[3] + "  [Bins: " + f[4] + "]");
            }
        }
        System.out.println("---------- DIRTY SPOTS ----------");
        int pending = 0;
        for (int i = 0; i < lines.length; i++) {
            String[] f = lines[i].split("\\|", -1);   // DIRTY|ID|Area|Desc|Reporter|Status|Photo
            if (f[0].equals("DIRTY") && f.length >= 6) {
                if (f[5].equals("PENDING")) {
                    pending++;
                }
                System.out.println(f[1] + "  " + f[2] + " - " + f[3]
                        + "  [" + f[5] + "]  reported by " + f[4]);
            }
        }
        if (currentUser != null && currentUser.getRole().equals("GOV") && pending > 0) {
            System.out.println("*** ALERT: " + pending + " dirty spot(s) waiting for cleanup ***");
        }
        return pending;
    }

    private void showEvents() {
        String text;
        synchronized (manager) {
            text = manager.getEventsText();
        }
        System.out.println("---------- COMMUNITY EVENTS ----------");
        if (text.isEmpty()) {
            System.out.println("(no events yet)");
            return;
        }
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            // EventID|Title|Category|Date|MaxCap|Count|P1,P2
            String[] f = lines[i].split("\\|", -1);
            if (f.length >= 7) {
                System.out.println(f[0] + "  " + f[1] + "  (" + f[2] + ", " + f[3] + ")  "
                        + f[5] + "/" + f[4] + " joined"
                        + ("NONE".equals(f[6]) ? "" : "  -> " + f[6])
                        // Subak: reward points and status are fields 9 and 11
                        + (f.length >= 12 ? "  [" + f[9] + " pts, " + f[11] + "]" : ""));
            }
        }
    }

    private void joinEvent() {
        showEvents();
        String eventId = readText("Event ID to join: ").toUpperCase();
        try {
            String result;
            synchronized (manager) {
                result = manager.joinEvent(currentUser.getUserId(), eventId);
            }
            if (result == null) {
                System.out.println("[!] Event not found.");
            } else {
                System.out.println(result + "  Points now: " + currentUser.getPoints());
            }
        } catch (DuplicateJoinException e) {
            System.out.println("[DuplicateJoinException] " + e.getMessage());
        } catch (EventFullException e) {
            System.out.println("[EventFullException] " + e.getMessage());
        } catch (EventClosedException e) {
            System.out.println("[EventClosedException] " + e.getMessage());
        }
    }

    private void logTrash() {
        String eventId = readText("Event ID (press Enter if not part of an event): ").toUpperCase();
        if (eventId.isEmpty()) {
            eventId = "NONE";
        }
        String type = readText("Trash type (e.g. Plastic, Organic, Glass): ");
        double weight = readDouble("Weight in kg: ");
        try {
            String result;
            synchronized (manager) {
                result = manager.logTrash(currentUser.getUserId(), eventId, type, weight);
            }
            if (result == null) {
                System.out.println("[!] User not found.");
                return;
            }
            String[] f = result.split("\\|");          // points|Level X|Badge
            System.out.println("Logged! +" + f[0] + " points. You are now "
                    + f[1] + " (" + f[2] + ").");
        } catch (InvalidTrashInputException e) {
            System.out.println("[InvalidTrashInputException] " + e.getMessage());
        }
    }

    // Uses the AI reply as a feature: step-by-step Bali sorting advice.
    // AIServiceException is caught here so the menu keeps running offline.
    private void askAI() {
        String item = readText("Which waste item do you want to throw away? ");
        if (item.isEmpty()) {
            System.out.println("[!] Please type an item.");
            return;
        }
        System.out.println("Asking the AI Waste Sorter...");
        try {
            String reply = aiHelper.ask(item);
            System.out.println("---------- AI SORTING ADVICE ----------");
            System.out.println(reply);
        } catch (AIServiceException e) {
            System.out.println("[AIServiceException] " + e.getMessage());
            System.out.println(AIHelper.FALLBACK_MESSAGE);
        }
    }

    // ======================= LOCAL / TOURIST =======================

    private void reportDirtySpot() {
        String area = readText("Area (e.g. Kuta Beach): ");
        String desc = readText("Describe the rubbish: ");
        if (area.isEmpty() || desc.isEmpty()) {
            System.out.println("[!] Area and description required.");
            return;
        }
        DirtySpot spot;
        synchronized (manager) {
            spot = manager.reportDirtySpot(currentUser.getUserId(), area, desc);
        }
        if (spot == null) {
            System.out.println("[!] Could not report this spot.");
        } else {
            // Points come from User.calculateBonusPoints() (polymorphism):
            // a LocalVolunteer gets +15 when the spot is verified, others 0.
            int bonus = currentUser.calculateBonusPoints("REPORT_VERIFIED");
            System.out.println("Reported as " + spot.getSpotId()
                    + ". Government staff have been alerted."
                    + (bonus > 0 ? " You get +" + bonus + " pts once it is cleaned." : ""));
        }
    }

    // ======================= ORGANIZER =======================

    private void createEvent() {
        String title = readText("Event title: ");
        String category = readText("Category (CLEANUP / FUN RUN / FUNDRAISING / AWARENESS): ");
        String date = readText("Date (YYYY-MM-DD): ");
        int maxCap = readInt("Maximum participants (1-500): ", 1, 500);
        int points = readInt("Reward points for each volunteer (0-"
                + BaliEcoManager.MAX_EVENT_POINTS + "): ", 0, BaliEcoManager.MAX_EVENT_POINTS);
        try {
            CleanupEvent event;
            synchronized (manager) {
                event = manager.createEvent(currentUser.getUserId(), title, category, date,
                        maxCap, 0.0, 0.0, points);
            }
            if (event == null) {
                System.out.println("[!] Title, category and date are required.");
            } else {
                System.out.println("Event " + event.getEventId() + " created! +50 organizer points.");
            }
        } catch (UnauthorizedAccessException e) {
            System.out.println("[UnauthorizedAccessException] " + e.getMessage());
        }
    }

    // Subak: the organizer changes an open event's reward points.
    private void setEventPoints() {
        showEvents();
        String eventId = readText("Event ID: ").toUpperCase();
        int points = readInt("New reward points (0-" + BaliEcoManager.MAX_EVENT_POINTS + "): ",
                0, BaliEcoManager.MAX_EVENT_POINTS);
        try {
            String result;
            synchronized (manager) {
                result = manager.setEventPoints(currentUser.getUserId(), eventId, points);
            }
            System.out.println(result == null ? "[!] Event not found." : result + ".");
        } catch (UnauthorizedAccessException e) {
            System.out.println("[UnauthorizedAccessException] " + e.getMessage());
        } catch (EventClosedException e) {
            System.out.println("[EventClosedException] " + e.getMessage());
        }
    }

    // Subak: the organizer marks an event complete; every participant
    // receives the event's reward points once.
    private void completeEvent() {
        showEvents();
        String eventId = readText("Event ID to mark complete: ").toUpperCase();
        try {
            String result;
            synchronized (manager) {
                result = manager.completeEvent(currentUser.getUserId(), eventId);
            }
            if (result == null) {
                System.out.println("[!] Event not found.");
            } else {
                String[] f = result.split("\\|");      // paid|points
                System.out.println("Event completed. " + f[0] + " volunteer(s) earned "
                        + f[1] + " points each.");
            }
        } catch (UnauthorizedAccessException e) {
            System.out.println("[UnauthorizedAccessException] " + e.getMessage());
        } catch (EventClosedException e) {
            System.out.println("[EventClosedException] " + e.getMessage());
        }
    }

    private void generateReport() {
        String report;
        synchronized (manager) {
            report = manager.generateSummaryReport();
        }
        System.out.println("---------- IMPACT REPORT ----------");
        System.out.println(report);
        System.out.println("(saved to data/cleanup_report.txt)");
    }

    // ======================= GOV =======================

    private void addBinSpot() {
        String area = readText("Area (e.g. Ubud Center): ");
        String desc = readText("Landmark description: ");
        String bins = readText("Bin types, comma separated (e.g. Organic,Plastic,General): ");
        if (area.isEmpty() || desc.isEmpty()) {
            System.out.println("[!] Area and description required.");
            return;
        }
        try {
            BinSpot spot;
            synchronized (manager) {
                spot = manager.addBinSpot(currentUser.getUserId(), area, desc, bins);
            }
            System.out.println("Bin spot " + spot.getSpotId() + " added.");
        } catch (UnauthorizedAccessException e) {
            System.out.println("[UnauthorizedAccessException] " + e.getMessage());
        }
    }

    private void verifyCleanup() {
        int pending = showSpots();
        if (pending == 0) {
            System.out.println("No PENDING dirty spots to verify.");
            return;
        }
        String spotId = readText("Spot ID that was cleaned: ").toUpperCase();
        String photo = readText("Photo proof file path (.jpg/.jpeg/.png): ");
        try {
            String result;
            synchronized (manager) {
                result = manager.verifyDirtySpot(currentUser.getUserId(), spotId, photo);
            }
            if (result == null) {
                System.out.println("[!] Dirty spot not found.");
            } else {
                System.out.println(result + ". Your points: " + currentUser.getPoints()
                        + " (reporter gets +15 if they are a Local Volunteer).");
            }
        } catch (MissingEvidenceException e) {
            System.out.println("[MissingEvidenceException] " + e.getMessage());
        } catch (UnauthorizedAccessException e) {
            System.out.println("[UnauthorizedAccessException] " + e.getMessage());
        }
    }

    // ======================= safe input helpers =======================

    // Reads one line. '|' is replaced because it is the .txt file separator.
    // If the input stream ends we signal run() to stop the menu cleanly.
    private String readText(String label) {
        System.out.print(label);
        if (!scanner.hasNextLine()) {
            throw new InputClosedSignal();
        }
        return scanner.nextLine().trim().replace("|", "/");
    }

    // Keeps asking until the user types a whole number between min and max.
    private int readInt(String label, int min, int max) {
        while (true) {
            String text = readText(label);
            try {
                int value = Integer.parseInt(text);
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // fall through to the message below
            }
            System.out.println("[!] Please enter a number from " + min + " to " + max + ".");
        }
    }

    // Keeps asking until the user types a number. The 0-500 kg range is
    // NOT checked here on purpose: BaliEcoManager throws
    // InvalidTrashInputException so the custom exception can be demonstrated.
    private double readDouble(String label) {
        while (true) {
            String text = readText(label);
            try {
                double value = Double.parseDouble(text);
                if (!Double.isNaN(value) && !Double.isInfinite(value)) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // fall through
            }
            System.out.println("[!] Please enter a number, e.g. 4.5");
        }
    }

    private String progressBar(int percent) {
        String bar = "";
        for (int i = 0; i < 20; i++) {
            bar += (i < percent / 5) ? "#" : "-";
        }
        return bar;
    }
}
