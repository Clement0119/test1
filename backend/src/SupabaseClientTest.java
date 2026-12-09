import exceptions.SupabaseUnavailableException;

// ==================== SupabaseClientTest.java ====================
// Round-trip test against a real Supabase project (Task 3 of the sync
// plan). Run it AFTER pasting SUPABASE_URL + SUPABASE_ANON_KEY into
// config.txt; without them it prints SKIPPED and exits 0 so it is safe
// inside any CI or grader run:
//
//   javac -encoding UTF-8 -d build backend/src/*.java backend/src/exceptions/*.java
//   java -cp build SupabaseClientTest
//
// Uses one sacrificial row (user_id=TESTSYNC001) and deletes it at the
// end, so it never touches real demo data.
public class SupabaseClientTest {
    private static int pass = 0;
    private static int fail = 0;

    public static void main(String[] args) throws Exception {
        SupabaseConfig config = SupabaseConfig.load();
        if (!config.enabled()) {
            System.out.println("SKIPPED - no Supabase config (config.txt without SUPABASE_URL/SUPABASE_ANON_KEY)");
            return;
        }
        SupabaseClient client = new SupabaseClient(config);
        String testId = "TESTSYNC001";

        check("reachable()", client.reachable());

        // round-trip one row through upsert + select
        String row = SupabaseClient.jsonObject(
                "user_id", SupabaseClient.jsonString(testId),
                "role", SupabaseClient.jsonString("LOCAL"),
                "name", SupabaseClient.jsonString("Round Trip \"Tester\""),
                "points", SupabaseClient.jsonNumber(45),
                "updated_at", SupabaseClient.jsonString("2026-12-08T10:00:00Z"),
                "machine_id", SupabaseClient.jsonString("selftest"));
        client.upsert("users", row);

        String[][] found = client.select("users",
                "user_id,role,name,points,machine_id", "user_id=eq." + testId);
        check("upsert -> select returns 1 row", found.length == 1);
        check("field values round-trip",
                found.length == 1
                        && "LOCAL".equals(found[0][1])
                        && "Round Trip \"Tester\"".equals(found[0][2])
                        && "45".equals(found[0][3])
                        && "selftest".equals(found[0][4]));

        // re-upsert overwrites (merge-duplicates), does not duplicate the row
        client.upsert("users", SupabaseClient.jsonObject(
                "user_id", SupabaseClient.jsonString(testId),
                "role", SupabaseClient.jsonString("GOV"),
                "name", SupabaseClient.jsonString("Updated"),
                "points", SupabaseClient.jsonNumber(50)));
        String[][] again = client.select("users",
                "user_id,role,points", "user_id=eq." + testId);
        check("second upsert updates in place",
                again.length == 1 && "GOV".equals(again[0][1])
                        && "50".equals(again[0][2]));

        // JSON helper edge cases that SyncManager relies on
        check("jsonString escapes quotes and backslashes",
                SupabaseClient.jsonString("a\"b\\c|d").equals("\"a\\\"b\\\\c|d\""));
        check("jsonNumber prints integers without decimals",
                SupabaseClient.jsonNumber(45.0).equals("45")
                        && SupabaseClient.jsonNumber(4.5).equals("4.5"));

        // select with an empty filter and an empty result set
        String[][] none = client.select("users", "user_id",
                "user_id=eq.NO_SUCH_USER_42");
        check("empty result -> 0 rows", none.length == 0);

        // cleanup: leave the cloud exactly as we found it
        try {
            client.delete("users", testId);
        } catch (SupabaseUnavailableException e) {
            System.out.println("  [WARN] cleanup delete failed: " + e.getMessage());
        }

        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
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
}
