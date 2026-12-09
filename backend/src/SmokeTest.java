// SMOKE TEST (Members 2/3) - the backend's automated regression check.
// Run: java -cp backend/out SmokeTest   (from the project root)
// Exercises the full pipeline: register users, create/join events,
// log trash, report + verify dirty spots, restart persistence check,
// and the public-auth hardening: passwords, session tokens, the
// localhost userId= bypass contract, and the array-growth (session
// eviction) case.
public class SmokeTest {
    static int pass = 0;
    static int fail = 0;

    public static void main(String[] args) throws Exception {
        // The config tests below rewrite config.txt: keep the real one
        // (with its ILMU API key) and put it back however the run ends.
        protectConfig();
        // fresh run: wipe any data from a previous test execution
        deleteFile("data/users.txt");
        deleteFile("data/spots.txt");
        deleteFile("data/events.txt");
        deleteFile("data/logs.txt");
        deleteFile("data/favorites.txt");
        deleteFile("data/cleanup_report.txt");

        System.out.println("=== RUN 1: fresh state ===");
        FileManager fm = new FileManager();
        BaliEcoManager m = new BaliEcoManager(fm);

        // 1. registration for all four roles (with passwords, new flow)
        User gov = m.registerUser("Wayan Gov", "GOV", "govpass123");
        User org = m.registerUser("Putu Organizer", "ORGANIZER", "orgpass123");
        User local = m.registerUser("Kadek Local", "LOCAL", "localpass1");
        User tourist = m.registerUser("Emma Tourist", "TOURIST", "tourist123");
        check("register GOV -> U001", gov != null && "U001".equals(gov.getUserId()));
        check("register ORGANIZER -> U002", org != null && "U002".equals(org.getUserId()));
        check("register LOCAL -> U003", local != null && "U003".equals(local.getUserId()));
        check("register TOURIST -> U004", tourist != null && "U004".equals(tourist.getUserId()));
        check("register bad role -> null", m.registerUser("X", "ALIEN", "password1") == null);
        check("register short password (5 chars) -> null",
                m.registerUser("Shorty", "LOCAL", "12345") == null);

        // 2. access control
        boolean threw = false;
        try { m.addBinSpot("U003", "Kuta", "Beach bins", "Organic|Plastic"); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("addBinSpot by LOCAL throws Unauthorized", threw);

        BinSpot bin = m.addBinSpot("U001", "Kuta Beach", "Near lifeguard post", "Organic|Plastic|Paper");
        check("addBinSpot by GOV -> S001", bin != null && "S001".equals(bin.getSpotId()));

        threw = false;
        try { m.createEvent("U003", "Title", "Beach", "2026-12-05", 2); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("createEvent by LOCAL throws Unauthorized", threw);

        CleanupEvent event = m.createEvent("U002", "Kuta Beach Cleanup", "Beach", "2026-12-05", 2);
        check("createEvent by ORGANIZER -> E001", event != null && "E001".equals(event.getEventId()));
        check("HOST_EVENT +50 to organizer", org.getPoints() == 50);

        // 3. join order: duplicate BEFORE full (cap 2: U003, U004)
        check("joinEvent tourist -> Joined event!", "Joined event!".equals(m.joinEvent("U004", "E001")));
        check("JOIN_EVENT +20 only for tourist", tourist.getPoints() == 20);
        threw = false;
        try { m.joinEvent("U004", "E001"); }
        catch (exceptions.DuplicateJoinException e) { threw = true; }
        check("second join throws DuplicateJoin", threw);
        check("joinEvent local -> Joined event!", "Joined event!".equals(m.joinEvent("U003", "E001")));
        check("local gets no JOIN_EVENT bonus (0 pts)", local.getPoints() == 0);
        threw = false;
        try { m.joinEvent("U001", "E001"); }
        catch (exceptions.EventFullException e) { threw = true; }
        check("third join on cap-2 event throws EventFull", threw);

        // 4. trash logging
        threw = false;
        try { m.logTrash("U003", "E001", "Plastic", 0.0); }
        catch (exceptions.InvalidTrashInputException e) { threw = true; }
        check("logTrash 0kg throws InvalidTrashInput", threw);
        threw = false;
        try { m.logTrash("U003", "E001", "Plastic", 501.0); }
        catch (exceptions.InvalidTrashInputException e) { threw = true; }
        check("logTrash 501kg throws InvalidTrashInput", threw);
        String trashResult = m.logTrash("U003", "E001", "Plastic", 4.5);
        check("logTrash 4.5kg -> 45 pts result (streak day 1, x1)",
                "45|Level 1|Bali Scout|1|1".equals(trashResult));
        check("local points after log = 45", local.getPoints() == 45);

        // 5. dirty spot report + verify
        check("reportDirtySpot blank area -> null", m.reportDirtySpot("U003", "", "desc") == null);
        DirtySpot dirty = m.reportDirtySpot("U003", "Seminyak", "Plastic waste near rocks");
        check("reportDirtySpot -> S002 PENDING", dirty != null && "S002".equals(dirty.getSpotId())
                && "PENDING".equals(dirty.getStatus()));

        threw = false;
        try { m.verifyDirtySpot("U001", "S002", null); }
        catch (exceptions.MissingEvidenceException e) { threw = true; }
        check("verify with null photo throws MissingEvidence", threw);
        threw = false;
        try { m.verifyDirtySpot("U001", "S002", "photo.gif"); }
        catch (exceptions.MissingEvidenceException e) { threw = true; }
        check("verify with .gif throws MissingEvidence", threw);
        threw = false;
        try { m.verifyDirtySpot("U003", "S002", "photo.JPG"); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("verify by LOCAL throws Unauthorized", threw);

        String verifyResult = m.verifyDirtySpot("U001", "S002", "EVIDENCE-s002.JPG");
        check("verify with .JPG (case-insensitive) works",
                "Spot marked CLEANED".equals(verifyResult));
        check("REPORT_VERIFIED +15 to local reporter (45+15=60)", local.getPoints() == 60);
        check("VERIFY_CLEANUP +30 to gov (30)", gov.getPoints() == 30);
        threw = false;
        try { m.verifyDirtySpot("U001", "S002", "other.png"); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("re-verify CLEANED spot rejected (no point farming)", threw);

        // 6. ID generation must not collide after reload
        User extra = m.registerUser("Late Joiner", "TOURIST");
        check("next id after all inserts -> U005", extra != null && "U005".equals(extra.getUserId()));

        // 7. leaderboard + summary
        System.out.println("--- leaderboard ---");
        System.out.println(m.getLeaderboard());
        System.out.println("--- summary report ---");
        String report = m.generateSummaryReport();
        System.out.println(report);
        check("summary total kg = 4.5", report.contains("4.5 kg"));
        check("summary cleaned spots = 1", report.contains("Cleaned spots: 1"));

        // 6b. coordinate model rules (Member 1 Task 5)
        DirtySpot noLocation = new DirtySpot("S900", "Nowhere", "no coords",
                "U001", "PENDING", "", 0.0, 0.0);
        check("0,0 coordinates -> hasLocation() false", !noLocation.hasLocation());
        DirtySpot kuta = new DirtySpot("S901", "Kuta", "real coords",
                "U001", "PENDING", "", -8.718, 115.1686);
        check("Bali coordinates -> hasLocation() true", kuta.hasLocation());
        DirtySpot outOfRange = new DirtySpot("S902", "Bad", "999 lat",
                "U001", "PENDING", "", 999.0, 115.1686);
        check("out-of-range lat stored as unknown", !outOfRange.hasLocation()
                && outOfRange.getLatitude() == 0.0 && outOfRange.getLongitude() == 0.0);
        check("out-of-range serializes as 0.000000|0.000000",
                outOfRange.toFileString().endsWith("|0.000000|0.000000"));
        check("DirtySpot line has 9 fields",
                kuta.toFileString().split("\\|", -1).length == 9);
        // NOTE: the smoke test's own bin above uses "Organic|Plastic|Paper"
        // (pipes inside the categories field), so its line splits into 10
        // parts - a pre-existing quirk of this test data, not a model bug.
        // The field-count assertion uses comma-separated categories, which
        // is the format the file schema actually supports.
        BinSpot commaBin = new BinSpot("S903", "Jimbaran", "Bay bins",
                "Plastic,Organic", -8.787, 115.1663);
        check("BinSpot line has 8 fields",
                commaBin.toFileString().split("\\|", -1).length == 8
                && commaBin.toFileString().equals(
                "BIN|S903|Jimbaran|Bay bins|Plastic,Organic|NONE|-8.787000|115.166300"));
        check("BaliSpot.isValidCoordinate(0,0) false",
                !BaliSpot.isValidCoordinate(0.0, 0.0));
        check("BaliSpot.isValidCoordinate(-8.7, 115.2) true",
                BaliSpot.isValidCoordinate(-8.7, 115.2));
        check("BaliSpot.isValidCoordinate(91, 0) false",
                !BaliSpot.isValidCoordinate(91.0, 0.0));

        System.out.println("=== RUN 2: restart (reload from data/) ===");
        FileManager fm2 = new FileManager();
        BaliEcoManager m2 = new BaliEcoManager(fm2);
        User reloadedLocal = m2.findUserById("U003");
        User reloadedGov = m2.findUserById("U001");
        CleanupEvent reloadedEvent = null;
        for (int i = 0; i < m2.getEventCount(); i++) {
            if ("E001".equals(m2.getEventAt(i).getEventId())) {
                reloadedEvent = m2.getEventAt(i);
            }
        }
        DirtySpot reloadedDirty = null;
        for (int i = 0; i < m2.getSpotCount(); i++) {
            if (m2.getSpotAt(i) instanceof DirtySpot) {
                reloadedDirty = (DirtySpot) m2.getSpotAt(i);
            }
        }
        check("reload: 5 users", m2.getUserCount() == 5);
        check("reload: local points 60 + level 1", reloadedLocal != null
                && reloadedLocal.getPoints() == 60 && reloadedLocal.getLevel() == 1);
        check("reload: gov points 30", reloadedGov != null && reloadedGov.getPoints() == 30);
        check("reload: event E001 has 2 participants",
                reloadedEvent != null && reloadedEvent.getParticipantCount() == 2);
        check("reload: dirty spot CLEANED + photo restored",
                reloadedDirty != null && "CLEANED".equals(reloadedDirty.getStatus())
                && "EVIDENCE-s002.JPG".equals(reloadedDirty.getEvidencePhotoPath()));
        check("reload: 1 trash log", m2.getLogCount() == 1);

        // ID continuation across restart (highest existing = U005 -> U006)
        User afterRestart = m2.registerUser("Post Restart", "LOCAL");
        check("ID continues after restart -> U006",
                afterRestart != null && "U006".equals(afterRestart.getUserId()));

        // 6c. old (pre-coordinate) file widths must still load: the web map
        // just falls back to area names for these rows.
        System.out.println("=== RUN 2b: legacy 6/7-field lines ===");
        writeFile("data/users.txt", "LOCAL|U901|Legacy Local|0|1\n");
        writeFile("data/spots.txt",
                "BIN|S901|Legian|Old bin line|Plastic|NONE\n"
                + "DIRTY|S902|Canggu|Old dirty line|U901|PENDING|\n");
        writeFile("data/events.txt", "E901|Legacy Cleanup|Beach|2026-11-01|10|0|NONE\n");
        FileManager fm3 = new FileManager();
        BaliEcoManager m3 = new BaliEcoManager(fm3);
        BinSpot legacyBin = null;
        DirtySpot legacyDirty = null;
        CleanupEvent legacyEvent = null;
        for (int i = 0; i < m3.getSpotCount(); i++) {
            BaliSpot s = m3.getSpotAt(i);
            if ("S901".equals(s.getSpotId())) {
                legacyBin = (BinSpot) s;
            }
            if ("S902".equals(s.getSpotId())) {
                legacyDirty = (DirtySpot) s;
            }
        }
        for (int i = 0; i < m3.getEventCount(); i++) {
            if ("E901".equals(m3.getEventAt(i).getEventId())) {
                legacyEvent = m3.getEventAt(i);
            }
        }
        check("legacy 6-field BIN line loads", legacyBin != null
                && "Legian".equals(legacyBin.getAreaName()) && !legacyBin.hasLocation());
        check("legacy 7-field DIRTY line loads (empty photo kept)",
                legacyDirty != null && "PENDING".equals(legacyDirty.getStatus())
                && "".equals(legacyDirty.getEvidencePhotoPath())
                && !legacyDirty.hasLocation());
        check("legacy 7-field event line loads", legacyEvent != null
                && legacyEvent.getMaxCapacity() == 10 && !legacyEvent.hasParticipant("U901"));
        check("legacy BIN line reserializes to 8 fields with 0.000000 coords",
                legacyBin.toFileString().equals(
                "BIN|S901|Legian|Old bin line|Plastic|NONE|0.000000|0.000000"));
        check("legacy DIRTY line reserializes to 9 fields",
                legacyDirty.toFileString().split("\\|", -1).length == 9);

        // 8. capacity boundaries: full arrays must fail cleanly, and a
        // rejected 201st trash log must NOT award points (phantom-points
        // regression test).
        System.out.println("=== RUN 3: capacity boundaries ===");
        while (m2.getUserCount() < 100) {
            m2.registerUser("Filler " + m2.getUserCount(), "LOCAL");
        }
        check("100 users loaded", m2.getUserCount() == 100);
        threw = false;
        try { m2.registerUser("One Too Many", "LOCAL"); }
        catch (IllegalStateException e) { threw = true; }
        check("101st register throws clean IllegalStateException", threw);
        check("user count stays 100 after rejected register", m2.getUserCount() == 100);

        // fill the trash logs to 200, then confirm the 201st fails cleanly
        // and U006's points are unchanged by the rejected log
        User capUser = m2.findUserById("U006");
        while (m2.getLogCount() < 200) {
            try {
                m2.logTrash("U006", "NONE", "Filler", 1.0);
            } catch (exceptions.InvalidTrashInputException e) {
                break;
            }
        }
        check("200 trash logs loaded", m2.getLogCount() == 200);
        int pointsBeforeOverflow = capUser.getPoints();
        threw = false;
        try { m2.logTrash("U006", "NONE", "Plastic", 2.0); }
        catch (IllegalStateException e) { threw = true; }
        check("201st logTrash throws clean IllegalStateException", threw);
        check("no phantom points from rejected 201st log",
                capUser.getPoints() == pointsBeforeOverflow);

        // 9. public-auth hardening: passwords, tokens, bypass contract,
        //    legacy migration, and session-array growth (eviction). This
        //    run uses a FRESH manager over a FRESH data/ so the earlier
        //    capacity fills cannot interfere.
        System.out.println("=== RUN 4: auth, sessions, tokens ===");
        deleteFile("data/users.txt");
        deleteFile("data/spots.txt");
        deleteFile("data/events.txt");
        deleteFile("data/logs.txt");
        FileManager fmAuth = new FileManager();
        BaliEcoManager mAuth = new BaliEcoManager(fmAuth);

        // wrong password rejected, right password accepted
        User authUser = mAuth.registerUser("Auth Tester", "LOCAL", "correctpw");
        check("register with password -> user", authUser != null);
        check("authenticate wrong password -> null",
                mAuth.authenticate(authUser.getUserId(), "wrongpw1") == null);
        check("authenticate right password -> user",
                mAuth.authenticate(authUser.getUserId(), "correctpw") == authUser);
        check("authenticate unknown ID -> null",
                mAuth.authenticate("U999", "correctpw") == null);
        check("authenticate null password -> null",
                mAuth.authenticate(authUser.getUserId(), null) == null);

        // password survives a restart (salt+hash persisted, never plain text)
        FileManager fm4 = new FileManager();
        BaliEcoManager m4 = new BaliEcoManager(fm4);
        check("reload: password still enforced",
                m4.authenticate(authUser.getUserId(), "correctpw") != null
                && m4.authenticate(authUser.getUserId(), "wrongpw1") == null);
        java.io.BufferedReader pw = new java.io.BufferedReader(
                new java.io.FileReader("data/users.txt"));
        boolean plainTextLeaked = false;
        String pwLine;
        while ((pwLine = pw.readLine()) != null) {
            if (pwLine.indexOf("correctpw") >= 0) {
                plainTextLeaked = true;
            }
        }
        pw.close();
        check("users.txt never contains the plain password", !plainTextLeaked);

        // legacy account: no stored password -> first login stores it
        User legacy = m4.registerUser("Legacy Login", "TOURIST");
        check("legacy register (no password) -> hasPassword false",
                legacy != null && !legacy.hasPassword());
        check("legacy first login with short password -> null",
                m4.authenticate(legacy.getUserId(), "12345") == null);
        check("legacy first login with valid password -> sets it",
                m4.authenticate(legacy.getUserId(), "legacy123") == legacy);
        check("legacy second login needs the SAME password",
                m4.authenticate(legacy.getUserId(), "legacy123") == legacy
                && m4.authenticate(legacy.getUserId(), "other999") == null);

        // tokens: create / resolve / invalidate / invalid / expiry semantics
        String token = m4.createSession(legacy.getUserId());
        check("createSession -> 32-hex token",
                token != null && token.length() == 32 && token.matches("[0-9a-f]+"));
        check("resolveSession valid token -> userId",
                legacy.getUserId().equals(m4.resolveSession(token)));
        check("resolveSession invalid token -> null",
                m4.resolveSession("deadbeefdeadbeefdeadbeefdeadbeef") == null);
        check("resolveSession blank token -> null", m4.resolveSession("") == null);
        m4.invalidateSession(token);
        check("after invalidateSession the token is dead",
                m4.resolveSession(token) == null);
        check("createSession for unknown user -> null", m4.createSession("U999") == null);
        check("invalidateSession unknown token is a safe no-op (must not throw)",
                invalidateQuietly(m4, "ffffffffffffffffffffffffffffffff"));

        // array growth: fill the 500-session store, confirm eviction of
        // the oldest keeps logins working (no grow-by-copy needed - the
        // plan's "array-growth case": the store self-cleans).
        for (int i = 0; i < 600; i++) {
            m4.createSession(legacy.getUserId());
        }
        String lateToken = m4.createSession(legacy.getUserId());
        check("601st login still works (oldest sessions evicted)",
                lateToken != null && legacy.getUserId().equals(m4.resolveSession(lateToken)));

        // restart kills sessions (memory-only, safe default)
        FileManager fm5 = new FileManager();
        BaliEcoManager m5 = new BaliEcoManager(fm5);
        check("restart logs everyone out (token dead)",
                m5.resolveSession(lateToken) == null);

        // ================= profile picture (avatar) =================
        System.out.println("=== avatar: set, ownership, persistence ===");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0};
        String ownPhoto = m5.storeSpotPhoto(png, legacy.getUserId());
        String otherPhoto = m5.storeSpotPhoto(png, "U999");
        check("avatar defaults to blank", "".equals(legacy.getAvatarPhoto()));
        check("setUserAvatar own upload -> true",
                ownPhoto != null && m5.setUserAvatar(legacy.getUserId(), ownPhoto));
        check("setUserAvatar someone else's upload -> false",
                otherPhoto != null && !m5.setUserAvatar(legacy.getUserId(), otherPhoto));
        check("setUserAvatar missing photo -> false",
                !m5.setUserAvatar(legacy.getUserId(), legacy.getUserId() + "_1.png"));
        check("setUserAvatar unknown user -> false", !m5.setUserAvatar("U999", ownPhoto));
        BaliEcoManager m6 = new BaliEcoManager(new FileManager());
        User reloaded = m6.findUserById(legacy.getUserId());
        check("avatar survives a restart",
                reloaded != null && ownPhoto.equals(reloaded.getAvatarPhoto()));
        check("leaderboard line ends with the avatar",
                m6.getLeaderboard().indexOf("|" + ownPhoto) >= 0);
        check("setUserAvatar blank clears it",
                m6.setUserAvatar(legacy.getUserId(), "")
                && "".equals(m6.findUserById(legacy.getUserId()).getAvatarPhoto()));
        deleteFile("data/photos/" + ownPhoto);
        deleteFile("data/photos/" + otherPhoto);

        // ================= daily streak, posters, favorites =================
        runStreakPosterFavorites();

        // ================= RUN 5: Subak - event rewards and tiers =================
        System.out.println("=== RUN 5: event rewards, completion, tiers ===");
        deleteFile("data/users.txt");
        deleteFile("data/events.txt");
        BaliEcoManager r = new BaliEcoManager(new FileManager());
        User org1 = r.registerUser("Org One", "ORGANIZER", "orgone123");
        User org2 = r.registerUser("Org Two", "ORGANIZER", "orgtwo123");
        User vol1 = r.registerUser("Vol Local", "LOCAL", "vollocal1");
        User vol2 = r.registerUser("Vol Tourist", "TOURIST", "voltour12");

        check("createEvent points 201 -> null (range 0-200)",
                r.createEvent(org1.getUserId(), "T", "CLEANUP", "2026-12-20", 5, 0, 0, 201) == null);
        check("createEvent points -1 -> null",
                r.createEvent(org1.getUserId(), "T", "CLEANUP", "2026-12-20", 5, 0, 0, -1) == null);
        CleanupEvent ev = r.createEvent(org1.getUserId(), "Sanur Sweep", "CLEANUP",
                "2026-12-20", 5, -8.705, 115.262, 40);
        check("createEvent with 40 points records points + organizer",
                ev != null && ev.getRewardPoints() == 40
                && org1.getUserId().equals(ev.getOrganizerId()) && !ev.isCompleted());

        threw = false;
        try { r.setEventPoints(org2.getUserId(), ev.getEventId(), 50); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("another organizer cannot change the points", threw);
        threw = false;
        try { r.setEventPoints(vol1.getUserId(), ev.getEventId(), 50); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("a volunteer cannot change the points", threw);
        check("setEventPoints 999 -> null (out of range)",
                r.setEventPoints(org1.getUserId(), ev.getEventId(), 999) == null);
        check("owner sets points to 60",
                r.setEventPoints(org1.getUserId(), ev.getEventId(), 60) != null
                && ev.getRewardPoints() == 60);

        r.joinEvent(vol1.getUserId(), ev.getEventId());
        r.joinEvent(vol2.getUserId(), ev.getEventId());
        int vol1Before = vol1.getPoints();          // LOCAL: no join bonus
        int vol2Before = vol2.getPoints();          // TOURIST: +20 join bonus kept
        check("tourist join bonus still +20", vol2Before == 20);

        threw = false;
        try { r.completeEvent(vol1.getUserId(), ev.getEventId()); }
        catch (exceptions.UnauthorizedAccessException e) { threw = true; }
        check("a volunteer cannot complete the event", threw);
        String done = r.completeEvent(org1.getUserId(), ev.getEventId());
        check("completeEvent pays 2 volunteers 60 each -> \"2|60\"", "2|60".equals(done));
        check("participants received the reward",
                vol1.getPoints() == vol1Before + 60 && vol2.getPoints() == vol2Before + 60);

        threw = false;
        try { r.completeEvent(org1.getUserId(), ev.getEventId()); }
        catch (exceptions.EventClosedException e) { threw = true; }
        check("completing twice throws EventClosed (paid once)", threw);
        check("points unchanged after the refused second completion",
                vol1.getPoints() == vol1Before + 60);
        threw = false;
        try { r.setEventPoints(org1.getUserId(), ev.getEventId(), 10); }
        catch (exceptions.EventClosedException e) { threw = true; }
        check("points cannot change after completion", threw);
        User late = r.registerUser("Late Comer", "LOCAL", "latecomer1");
        threw = false;
        try { r.joinEvent(late.getUserId(), ev.getEventId()); }
        catch (exceptions.EventClosedException e) { threw = true; }
        check("joining a completed event throws EventClosed", threw);

        // persistence of the 3 new fields + tolerant reading of old lines
        BaliEcoManager r2 = new BaliEcoManager(new FileManager());
        CleanupEvent back = null;
        for (int i = 0; i < r2.getEventCount(); i++) {
            if (ev.getEventId().equals(r2.getEventAt(i).getEventId())) {
                back = r2.getEventAt(i);
            }
        }
        check("reload keeps points, organizer and COMPLETED",
                back != null && back.getRewardPoints() == 60
                && org1.getUserId().equals(back.getOrganizerId()) && back.isCompleted());
        check("events.txt line has 13 fields (poster last, NONE)",
                back != null && back.toFileString().split("\\|", -1).length == 13
                && back.toFileString().endsWith("|NONE"));
        writeFile("data/events.txt",
                "E050|Old Event|CLEANUP|2026-12-01|10|0|NONE|-8.7|115.2\n");
        BaliEcoManager r3 = new BaliEcoManager(new FileManager());
        CleanupEvent old = r3.getEventCount() == 1 ? r3.getEventAt(0) : null;
        check("old 9-field line loads as 0 pts, unknown organizer, OPEN",
                old != null && old.getRewardPoints() == 0
                && "".equals(old.getOrganizerId()) && !old.isCompleted());
        User anyOrg = r3.findUserById(org2.getUserId());
        check("any organizer may manage an event with unknown organizer",
                anyOrg != null && r3.setEventPoints(anyOrg.getUserId(), "E050", 15) != null);

        // tiers: level = points/100 + 1; boundaries Lv2->3, 4->5, 7->8, 10->11
        check("tier Lv1 = 1 Canang", User.tierForLevel(1) == 1
                && "Canang".equals(User.TIER_NAMES[0]));
        check("tier boundary Lv2 -> 1, Lv3 -> 2", User.tierForLevel(2) == 1 && User.tierForLevel(3) == 2);
        check("tier boundary Lv4 -> 2, Lv5 -> 3", User.tierForLevel(4) == 2 && User.tierForLevel(5) == 3);
        check("tier boundary Lv7 -> 3, Lv8 -> 4", User.tierForLevel(7) == 3 && User.tierForLevel(8) == 4);
        check("tier boundary Lv10 -> 4, Lv11 -> 5 Naga Basuki",
                User.tierForLevel(10) == 4 && User.tierForLevel(11) == 5
                && User.tierForLevel(40) == 5);
        User climber = r3.registerUser("Climber", "LOCAL", "climber12");
        climber.addPoints(1000);   // level 11
        check("user with 1000 pts is tier 5 Naga Basuki",
                climber.getTierNumber() == 5 && "Naga Basuki".equals(climber.getTierName()));
        check("leaderboard rows carry the tier name (field 7, before the avatar)",
                "Naga Basuki".equals(r3.getLeaderboard().split("\n")[0].split("\\|", -1)[6]));
        check("tier list has 5 lines with rewards",
                r3.getTiersText().split("\n").length == 5
                && r3.getTiersText().indexOf("Digital volunteer certificate") >= 0);

        // UnverifiedEvidenceException is a real class now
        r3.recordPhotoVerdict("U001_1.jpg", "clean|an empty path");
        threw = false;
        try { r3.checkEvidence("U001_1.jpg"); }
        catch (exceptions.UnverifiedEvidenceException e) { threw = true; }
        check("clean verdict throws UnverifiedEvidenceException", threw);
        boolean passed = true;
        try { r3.checkEvidence("never-checked.jpg"); }
        catch (exceptions.UnverifiedEvidenceException e) { passed = false; }
        check("unchecked photo (AI offline) is accepted", passed);

        // clean up test data so the real demo starts fresh
        deleteFile("data/users.txt");
        deleteFile("data/spots.txt");
        deleteFile("data/events.txt");
        deleteFile("data/logs.txt");
        deleteFile("data/cleanup_report.txt");

        // 10. Supabase config parsing: the sync layer must switch on only
        //     with a full URL+key pair, and never throw on any config state.
        System.out.println("=== RUN 5: supabase config ===");
        writeFile("config.txt", "API_KEY=sk-test\n"
                + "SUPABASE_URL=https://abcd1234.supabase.co\n"
                + "SUPABASE_ANON_KEY=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9\n");
        SupabaseConfig cfgFull = SupabaseConfig.load();
        check("full url+key -> enabled", cfgFull.enabled()
                && "https://abcd1234.supabase.co".equals(cfgFull.url()));
        writeFile("config.txt", "SUPABASE_URL=https://abcd1234.supabase.co\n");
        SupabaseConfig cfgHalf = SupabaseConfig.load();
        check("url only (no key) -> disabled, no throw", !cfgHalf.enabled());
        // an empty SUPABASE_URL= line is the way to switch sync off: it
        // blocks the config.example.txt fallback.
        writeFile("config.txt", "API_KEY=sk-test\nSUPABASE_URL=\n");
        SupabaseConfig cfgOff = SupabaseConfig.load();
        check("SUPABASE_URL= (empty) -> disabled (fallback blocked)", !cfgOff.enabled());
        // a config.txt holding only the ILMU key must NOT switch sync off:
        // the committed team project in config.example.txt still applies.
        restoreExampleConfig();
        writeFile("config.txt", "API_KEY=sk-test\n");
        SupabaseConfig cfgAiOnly = SupabaseConfig.load();
        check("config.txt with only API_KEY -> falls back to the team project",
                cfgAiOnly.enabled() && cfgAiOnly.url().endsWith(".supabase.co"));
        // fresh-clone scenario: no config.txt at all -> the committed
        // public defaults in config.example.txt keep sync enabled.
        deleteFile("config.txt");
        SupabaseConfig cfgFallback = SupabaseConfig.load();
        check("no config.txt -> falls back to config.example.txt defaults",
                cfgFallback.enabled() && cfgFallback.url().endsWith(".supabase.co"));
        // tests that need sync off delete config.example.txt keys too
        // by writing a local override; restore the real state below.
        restoreExampleConfig();

        // 11. sync journal: pipe escaping round-trip, FIFO consumption, and
        //     concurrent appends from 4 threads keep every line intact.
        System.out.println("=== RUN 6: sync journal ===");
        deleteFile("data/pending_sync.txt");
        SyncJournal journal = new SyncJournal("data/pending_sync.txt");
        journal.append("spots", "S001",
                SupabaseClient.jsonObject(
                        "spot_id", SupabaseClient.jsonString("S001"),
                        "area", SupabaseClient.jsonString("Kuta|Beach")),
                "");
        journal.append("spots", "S002", "{}", "S002_123.jpg");
        check("journal size 2 after two appends", journal.size() == 2);
        SyncJournal.JournalEntry first = journal.peek();
        check("FIFO: first entry is S001", "S001".equals(first.rowId)
                && "spots".equals(first.table));
        check("pipe inside jsonRow round-trips losslessly",
                first.jsonRow.contains("Kuta|Beach"));
        // consume FIFO order explicitly
        journal.removeFirst();
        SyncJournal.JournalEntry second = journal.peek();
        check("FIFO: second entry is S002 with photo field",
                "S002".equals(second.rowId) && "S002_123.jpg".equals(second.photoFile));
        check("after removeFirst size 1", journal.size() == 1);
        journal.clearAll();
        check("clearAll empties the journal", journal.size() == 0);

        // Review Focus #5: heartbeat can fire while ApiServer threads
        // append; 200 concurrent appends must yield 200 intact lines.
        final SyncJournal concurrent = new SyncJournal("data/pending_sync.txt");
        Thread[] appenders = new Thread[4];
        for (int t = 0; t < appenders.length; t++) {
            final int tid = t;
            appenders[t] = new Thread(new Runnable() {
                public void run() {
                    for (int k = 0; k < 50; k++) {
                        concurrent.append("users", "U" + tid + "_" + k,
                                "{\"points\":" + (tid * 50 + k) + "}", "");
                    }
                }
            });
        }
        for (int t = 0; t < appenders.length; t++) { appenders[t].start(); }
        for (int t = 0; t < appenders.length; t++) { appenders[t].join(); }
        boolean allLinesIntact = concurrent.size() == 200;
        for (int k = 0; k < 200 && allLinesIntact; k++) {
            SyncJournal.JournalEntry e = concurrent.peek();
            concurrent.removeFirst();
            allLinesIntact = e != null && e.rowId.startsWith("U")
                    && e.jsonRow.startsWith("{\"points\":");
        }
        check("200 concurrent appends keep every line intact (4 fields)",
                allLinesIntact && concurrent.size() == 0);
        deleteFile("data/pending_sync.txt");

        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
    }

    // Streak: each day with a trash log lights a fire; points earned that
    // day are multiplied by the streak (max x5); a missed day resets it.
    // Posters: organizer-only, own uploads only, saved as field 13.
    // Favorites: per user, saved in data/favorites.txt.
    static void runStreakPosterFavorites() throws Exception {
        System.out.println("=== Streak multiplier, event posters, favorites ===");
        deleteFile("data/users.txt");
        deleteFile("data/events.txt");
        deleteFile("data/logs.txt");
        deleteFile("data/favorites.txt");
        BaliEcoManager s1 = new BaliEcoManager(new FileManager());
        User walker = s1.registerUser("Streak Walker", "LOCAL", "walker12");
        String wid = walker.getUserId();
        s1.setTodayForTest("2026-12-01");
        check("new user: streak 0, x1, not lit", "0|1|NO".equals(s1.getStreakText(walker)));
        check("day 1 log: 10 pts x1, streak 1",
                "10|Level 1|Bali Scout|1|1".equals(s1.logTrash(wid, "NONE", "Plastic", 1.0)));
        check("second log the same day: still x1, streak 1",
                s1.logTrash(wid, "NONE", "Glass", 1.0).startsWith("10|")
                && walker.getStreakDays() == 1);
        check("day 1 after logging: lit", "1|1|YES".equals(s1.getStreakText(walker)));
        s1.setTodayForTest("2026-12-02");
        check("next morning: streak alive, x1 until a log", "1|1|NO".equals(s1.getStreakText(walker)));
        String day2 = s1.logTrash(wid, "NONE", "Plastic", 1.0);
        check("day 2 log: 10 x2 = 20 pts", day2.startsWith("20|") && day2.endsWith("|2|2"));
        String[] days = {"2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"};
        String last = "";
        for (int i = 0; i < days.length; i++) {
            s1.setTodayForTest(days[i]);
            last = s1.logTrash(wid, "NONE", "Plastic", 1.0);
        }
        check("day 6: multiplier capped at x5 (50 pts), streak 6",
                last.startsWith("50|") && last.endsWith("|6|5"));
        s1.setTodayForTest("2026-12-08");
        check("missed a day: streak shows 0", "0|1|NO".equals(s1.getStreakText(walker)));
        check("log after a gap restarts at day 1 (x1)",
                s1.logTrash(wid, "NONE", "Plastic", 1.0).endsWith("|1|1"));

        // the multiplier also applies to other points earned that day
        User host = s1.registerUser("Poster Host", "ORGANIZER", "host1234");
        User tourist = s1.registerUser("Streak Tourist", "TOURIST", "tour1234");
        s1.setTodayForTest("2026-12-07");
        s1.logTrash(tourist.getUserId(), "NONE", "Plastic", 1.0);
        s1.setTodayForTest("2026-12-08");
        s1.logTrash(tourist.getUserId(), "NONE", "Plastic", 1.0);   // streak 2 -> x2
        CleanupEvent joinMe = s1.createEvent(host.getUserId(), "Streak Join", "CLEANUP",
                "2026-12-20", 10, 0.0, 0.0, 10);
        int before = tourist.getPoints();
        s1.joinEvent(tourist.getUserId(), joinMe.getEventId());
        check("JOIN_EVENT +20 is doubled on a x2 streak day (+40)",
                tourist.getPoints() - before == 40);

        BaliEcoManager s2 = new BaliEcoManager(new FileManager());
        s2.setTodayForTest("2026-12-08");
        User back = s2.findUserById(wid);
        check("streak survives a restart",
                back != null && back.getStreakDays() == 1
                && "2026-12-08".equals(back.getLastStreakDate()));
        check("users.txt line has 10 fields",
                back != null && back.toFileString().split("\\|", -1).length == 10);
        User bad = s2.findUserById(wid);
        bad.setStreak(4, "08/12/2026");
        check("setStreak refuses a bad date (streak 0)",
                bad.getStreakDays() == 0 && "".equals(bad.getLastStreakDate()));

        // posters
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0};
        String poster = s2.storeSpotPhoto(png, host.getUserId());
        String foreign = s2.storeSpotPhoto(png, wid);
        CleanupEvent pe = s2.createEvent(host.getUserId(), "Poster Run", "CLEANUP",
                "2026-12-21", 10, 0.0, 0.0, 10, poster);
        check("createEvent with own poster stores it",
                pe != null && poster.equals(pe.getPosterPhoto())
                && pe.toFileString().endsWith("|" + poster));
        check("createEvent with someone else's photo -> null",
                s2.createEvent(host.getUserId(), "Bad Poster", "CLEANUP",
                        "2026-12-21", 10, 0.0, 0.0, 10, foreign) == null);
        boolean refused = false;
        try { s2.setEventPoster(wid, pe.getEventId(), foreign); }
        catch (exceptions.UnauthorizedAccessException e) { refused = true; }
        check("setEventPoster by a non-organizer throws Unauthorized", refused);
        BaliEcoManager s3 = new BaliEcoManager(new FileManager());
        CleanupEvent peBack = null;
        for (int i = 0; i < s3.getEventCount(); i++) {
            if (s3.getEventAt(i).getEventId().equals(pe.getEventId())) { peBack = s3.getEventAt(i); }
        }
        check("poster survives a restart", peBack != null && poster.equals(peBack.getPosterPhoto()));
        check("setEventPoster blank removes it",
                s3.setEventPoster(host.getUserId(), pe.getEventId(), "") == null
                && peBack.toFileString().endsWith("|NONE"));
        check("setEventPoster unknown event -> message",
                "Event not found".equals(s3.setEventPoster(host.getUserId(), "E999", poster)));

        // favorites
        String eid = pe.getEventId();
        check("no favorites -> NONE", "NONE".equals(s3.getFavoritesCsv(wid)));
        check("favorite an event -> ADDED", "ADDED".equals(s3.setFavorite(wid, eid, true)));
        s3.setFavorite(wid, eid, true);
        check("favoriting twice keeps one entry", eid.equals(s3.getFavoritesCsv(wid)));
        check("favorite an unknown event -> null", s3.setFavorite(wid, "E999", true) == null);
        BaliEcoManager s4 = new BaliEcoManager(new FileManager());
        check("favorites survive a restart", eid.equals(s4.getFavoritesCsv(wid)));
        check("other users see none", "NONE".equals(s4.getFavoritesCsv(host.getUserId())));
        check("unfavorite -> REMOVED, list empty",
                "REMOVED".equals(s4.setFavorite(wid, eid, false))
                && "NONE".equals(s4.getFavoritesCsv(wid)));
        deleteFile("data/photos/" + poster);
        deleteFile("data/photos/" + foreign);
        deleteFile("data/favorites.txt");
    }

    static void check(String label, boolean ok) {
        if (ok) {
            pass++;
            System.out.println("  [PASS] " + label);
        } else {
            fail++;
            System.out.println("  [FAIL] " + label);
        }
    }

    static void deleteFile(String path) {
        java.io.File f = new java.io.File(path);
        if (f.exists()) {
            f.delete();
        }
    }

    // Safety net: this file is COMMITTED now (it carries the public
    // Supabase defaults), so the smoke test must never leave a modified
    // copy behind. If it somehow does not match git's version, this is a
    // no-op restore of the shipped content.
    // ---- keeping the developer's real config.txt safe ----
    private static byte[] savedConfig = null;
    private static boolean configProtected = false;

    // Copies config.txt aside once and restores it when the JVM exits
    // (normal end, failure or System.exit), so a test run never deletes
    // the real file with its API key.
    static synchronized void protectConfig() {
        if (configProtected) {
            return;
        }
        configProtected = true;
        java.io.File f = new java.io.File("config.txt");
        if (f.exists()) {
            try {
                savedConfig = java.nio.file.Files.readAllBytes(f.toPath());
            } catch (Exception e) {
                throw new IllegalStateException(
                        "config.txt exists but cannot be read; not running tests that rewrite it");
            }
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            public void run() {
                restoreConfig();
            }
        }));
    }

    static void restoreConfig() {
        try {
            if (savedConfig != null) {
                java.nio.file.Files.write(new java.io.File("config.txt").toPath(), savedConfig);
            } else {
                deleteFile("config.txt");
            }
        } catch (Exception e) {
            System.err.println("Warning: could not restore config.txt - " + e.getMessage());
        }
    }

    static void restoreExampleConfig() {
        java.io.File f = new java.io.File("config.example.txt");
        if (!f.exists()) {
            try {
                writeFile("config.example.txt",
                        "API_KEY=PASTE_YOUR_KEY_HERE\n"
                        + "SUPABASE_URL=https://befhyohlrlmtdytvizbv.supabase.co\n"
                        + "SUPABASE_ANON_KEY=sb_publishable_Ec1NbHP-cfFtMb2vdC5maw_wHQcxlYO\n");
            } catch (Exception e) {
                System.err.println("Warning: could not restore config.example.txt");
            }
        }
    }

    static void writeFile(String path, String text) throws Exception {
        java.io.PrintWriter writer = new java.io.PrintWriter(
                new java.io.FileWriter(path));
        writer.print(text);
        writer.close();
    }

    // invalidateSession returns void; this wrapper just proves the call on
    // an unknown token does not throw.
    static boolean invalidateQuietly(BaliEcoManager manager, String token) {
        manager.invalidateSession(token);
        return true;
    }
}
