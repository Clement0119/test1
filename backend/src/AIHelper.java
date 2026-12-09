import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import exceptions.AIServiceException;

// ==================== AIHelper.java ====================
// Written by Member 3 (AI, HTTP Bridge, CLI).
// The ONLY class that talks to the AI: ILMU, Malaysia's own large language
// model by YTL AI Labs (OpenAI-style chat completions API).
//   1. Reads API_KEY (and optional MODEL) from config.txt  -> never hardcoded
//   2. Builds the JSON request with plain String concatenation
//   3. Sends an HTTP POST with java.net.HttpURLConnection
//   4. Extracts the answer text with indexOf() / substring()  -> no JSON library
//   5. Appends every reply shown to a user into data/ai_log.txt
// Any problem (no config.txt, no key, no internet, HTTP error, unexpected
// reply) becomes an AIServiceException. Callers catch it and show
// FALLBACK_MESSAGE, so the rest of the app keeps working offline.
public class AIHelper {

    private static final String CONFIG_FILE = "config.txt";
    private static final String API_URL = "https://api.ilmu.ai/v1/chat/completions";
    private static final String DEFAULT_MODEL = "ilmu-mini-v3.3";
    // ilmu-mini-v3.3 accepts image input per ILMU's model comparison page, so
    // the same cheap model can also judge a report photo.
    private static final String VISION_MODEL = "ilmu-mini-v3.3";
    private static final int CONNECT_TIMEOUT_MS = 8000;   // 8 s to reach the server
    private static final int READ_TIMEOUT_MS = 30000;     // 30 s to receive the answer

    // Offline Bali waste-sorting advice shown whenever the AI is unavailable.
    public static final String FALLBACK_MESSAGE =
            "AI Sorter is currently offline. General Bali Rule: "
            + "Organic waste (food, banana leaves, canang sari offerings) -> green Organic bin. "
            + "Clean plastic bottles, cans and paper -> yellow Recyclable bin. "
            + "Oily or mixed wrappers, tissues -> General waste bin. "
            + "Batteries, lamps and electronics are hazardous -> never put them in normal bins; "
            + "bring them to a DLHK collection point.";

    private FileManager fileManager;

    public AIHelper(FileManager fileManager) {
        this.fileManager = fileManager;
    }

    // Asks the AI how to dispose of one waste item in Bali.
    // Returns plain-text sorting steps, or throws AIServiceException.
    public String ask(String prompt) throws AIServiceException {
        return ask(prompt, "");
    }

    // Overload (WIX1002 Ch.8): the same question, answered in the reader's
    // language. language is a plain English name such as "Bahasa Melayu";
    // "" keeps the default English answer.
    public String ask(String prompt, String language) throws AIServiceException {
        if (prompt == null || prompt.trim().isEmpty()) {
            throw new AIServiceException("Empty question");
        }
        // One clean line: newlines and '|' would break the ai_log.txt format.
        String item = prompt.replace("\r", " ").replace("\n", " ").replace("|", "/").trim();

        // Step 1: read the key + model from config.txt
        String apiKey = readConfigValue("API_KEY");
        if (apiKey == null || apiKey.isEmpty() || apiKey.equals("PASTE_YOUR_KEY_HERE")) {
            throw new AIServiceException("No API_KEY in " + CONFIG_FILE);
        }
        String model = readConfigValue("MODEL");
        if (model == null || model.isEmpty()) {
            model = DEFAULT_MODEL;
        }

        // Step 2: build the JSON body by String concatenation, e.g.
        // {"model":"ilmu-mini-v3.3","messages":[{"role":"user","content":"..."}]}
        String requestJson = "{\"model\":\"" + escapeJson(model) + "\","
                + "\"messages\":[{\"role\":\"user\",\"content\":\""
                + escapeJson(buildPrompt(item) + languageRule(language)) + "\"}]}";

        // Step 3: send it and read the raw JSON reply
        String responseJson = sendPost(apiKey, requestJson);

        // Step 4: pull the answer text out of the JSON, which looks like
        // {"choices":[{"message":{"role":"assistant","content":"1. ..."}}]}
        String reply;
        try {
            reply = extractReplyText(responseJson);
        } catch (RuntimeException e) {     // e.g. a broken \\u escape
            throw new AIServiceException("Could not read AI reply", e);
        }
        if (reply == null || reply.trim().isEmpty()) {
            throw new AIServiceException("AI reply did not contain any text");
        }
        reply = reply.trim();

        // Step 5: log every reply that will be shown to the user
        fileManager.appendAiLog(item, reply);
        return reply;
    }

    // ==================== photo verification ====================
    // A volunteer's camera picture is sent to the multimodal model before the
    // spot is pinned. The answer is one line so it can be parsed without a
    // JSON library:  RUBBISH|plastic bottles on the sand   CLEAN|empty path
    // Returns "rubbish|...", "clean|..." or "unsure|...".
    public String checkPhoto(byte[] imageBytes, String fileName)
            throws AIServiceException {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new AIServiceException("Empty photo");
        }
        String reply = askVision(imageBytes, fileName, photoPrompt(), 200);
        fileManager.appendAiLog("photo:" + fileName, reply);
        return normaliseVerdict(reply);
    }

    // ==================== photo description ====================
    // Writes the report's "what you saw" text from the photo itself, so a
    // volunteer only has to take the picture. The location is NOT asked for:
    // the user already chose it on the map. Returns one plain line of at
    // most 200 characters (the report description limit).
    public String describePhoto(byte[] imageBytes, String fileName, String language)
            throws AIServiceException {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new AIServiceException("Empty photo");
        }
        String reply = askVision(imageBytes, fileName,
                describePrompt() + languageRule(language), 160);
        String line = reply.replace("|", "/").replace("\r", " ")
                .replace("\n", " ").replace("*", "").trim();
        // Models sometimes wrap the answer in quotes; strip one pair.
        if (line.length() >= 2 && line.startsWith("\"") && line.endsWith("\"")) {
            line = line.substring(1, line.length() - 1).trim();
        }
        if (line.isEmpty()) {
            throw new AIServiceException("AI reply did not contain any text");
        }
        if (line.length() > 200) {
            line = line.substring(0, 197).trim() + "...";
        }
        fileManager.appendAiLog("describe:" + fileName, line);
        return line;
    }

    private String describePrompt() {
        return "You help volunteers of 'Knights of Bali', an app that maps rubbish "
                + "in Bali so it can be cleaned up. Look at this photo of a reported spot. "
                + "Write ONE or TWO short sentences (under 35 words in total) describing "
                + "what litter is visible, roughly how much, and where it lies in the scene "
                + "(sand, roadside, river bank, drain...). Do not name the town or the "
                + "address. Plain text only: no markdown, no lists, no quotation marks, "
                + "no '|' character. If you see no rubbish, say so plainly.";
    }

    // Appended to a prompt so the answer comes back in the user's chosen
    // interface language. Blank or English needs no extra rule.
    private String languageRule(String language) {
        if (language == null || language.trim().isEmpty()
                || language.trim().equalsIgnoreCase("English")) {
            return "";
        }
        return " Write your whole answer in " + language.trim() + ".";
    }

    // One multimodal request: a text instruction plus the photo as a data
    // URI, in the OpenAI-compatible message format. Returns the trimmed
    // reply text, or throws AIServiceException for any failure.
    private String askVision(byte[] imageBytes, String fileName, String prompt,
            int maxTokens) throws AIServiceException {
        String apiKey = readConfigValue("API_KEY");
        if (apiKey == null || apiKey.isEmpty() || apiKey.equals("PASTE_YOUR_KEY_HERE")) {
            throw new AIServiceException("No API_KEY in " + CONFIG_FILE);
        }
        // Vision needs a multimodal model; VISION_MODEL lets a team override it
        // without touching the text-sorter MODEL setting.
        String model = readConfigValue("VISION_MODEL");
        if (model == null || model.isEmpty()) {
            model = VISION_MODEL;
        }
        String mime = fileName != null && fileName.toLowerCase().endsWith(".png")
                ? "image/png" : "image/jpeg";
        String base64 = java.util.Base64.getEncoder().encodeToString(imageBytes);

        // content is an array of parts: one text instruction, one image_url
        // data URI. This is the OpenAI-compatible multimodal message format.
        String requestJson = "{\"model\":\"" + escapeJson(model) + "\","
                + "\"messages\":[{\"role\":\"user\",\"content\":["
                + "{\"type\":\"text\",\"text\":\"" + escapeJson(prompt) + "\"},"
                + "{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:"
                + mime + ";base64," + base64 + "\"}}]}],"
                + "\"max_tokens\":" + maxTokens + "}";

        String responseJson = sendPost(apiKey, requestJson);
        String reply;
        try {
            reply = extractReplyText(responseJson);
        } catch (RuntimeException e) {
            throw new AIServiceException("Could not read AI reply", e);
        }
        if (reply == null || reply.trim().isEmpty()) {
            throw new AIServiceException("AI reply did not contain any text");
        }
        return reply.trim();
    }

    // Turns whatever the model wrote into "rubbish|detail" / "clean|detail" /
    // "unsure|detail". Anything unrecognised is treated as unsure, never as a
    // pass: the GUI accepts an unsure report but tells the user the AI could
    // not confirm it.
    private String normaliseVerdict(String reply) {
        String upper = reply.toUpperCase();
        String kind = "unsure";
        if (upper.startsWith("RUBBISH")) {
            kind = "rubbish";
        } else if (upper.startsWith("CLEAN")) {
            kind = "clean";
        }
        String detail = reply;
        int bar = reply.indexOf('|');
        if (bar >= 0) {
            detail = reply.substring(bar + 1);
        }
        detail = detail.replace("|", "/").replace("\r", " ")
                .replace("\n", " ").trim();
        if (detail.length() > 120) {
            detail = detail.substring(0, 120);
        }
        return kind + "|" + detail;
    }

    // Strict, short instruction: the model must answer one word + reason, and
    // is told not to guess. UNSURE is a first-class answer, because a blurred
    // night photo should not be treated as proof of rubbish.
    private String photoPrompt() {
        return "You verify reports for 'Knights of Bali', an app that maps rubbish "
                + "so volunteers can clean it. Look at this photo taken in Bali. "
                + "Does it clearly show litter or rubbish - plastic bottles, wrappers, "
                + "cans, food waste, debris - lying on the ground or floating in water? "
                + "Answer with exactly one line, no markdown, no extra words: "
                + "RUBBISH|<at most 10 words naming what you see> or "
                + "CLEAN|<at most 10 words saying what is there instead> or "
                + "UNSURE|<at most 10 words why you cannot tell>. "
                + "Do not guess: a dark, blurry or close-up photo of a person or a "
                + "wall is UNSURE, not RUBBISH.";
    }

    // The instruction sent to the AI. Asking for plain text (no markdown)
    // keeps the answer readable in both the console and the web chat card.
    private String buildPrompt(String item) {
        return "You are the AI Waste Sorter of 'Knights of Bali', an app that keeps "
                + "Bali's beaches and streets clean. A user in Bali asks how to dispose of: \""
                + item + "\". "
                + "Reply in plain text only (no markdown, no asterisks, no '|' character). "
                + "Give at most 5 short numbered steps: which bin it goes in "
                + "(Organic, Recyclable/Plastic, General, or Hazardous drop-off), "
                + "how to prepare it (rinse, separate parts, drain oil), "
                + "and one Bali-specific tip. Keep it under 120 words.";
    }

    // ---------------- config.txt ----------------

    // Reads a line like  KEY=value  from config.txt.
    // Returns null if the file or the key does not exist.
    private String readConfigValue(String key) throws AIServiceException {
        File file = new File(CONFIG_FILE);
        if (!file.exists()) {
            throw new AIServiceException(CONFIG_FILE + " not found (copy config.example.txt)");
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(file));
            String line = reader.readLine();
            while (line != null) {
                line = line.trim();
                if (line.startsWith(key + "=")) {
                    return line.substring(key.length() + 1).trim();
                }
                line = reader.readLine();
            }
            return null;
        } catch (Exception e) {
            throw new AIServiceException("Cannot read " + CONFIG_FILE, e);
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) { }
            }
        }
    }

    // ---------------- HTTP ----------------

    // POSTs the JSON body and returns the response body as text.
    // The key goes in a request header, not the URL, so it never appears in logs.
    private String sendPost(String apiKey, String body)
            throws AIServiceException {
        HttpURLConnection conn = null;
        try {
            URL url = java.net.URI.create(API_URL).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setDoOutput(true);

            OutputStream out = conn.getOutputStream();
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.close();

            int status = conn.getResponseCode();
            if (status != 200) {
                String errorBody = readStream(conn.getErrorStream());
                throw new AIServiceException("AI server returned HTTP " + status
                        + " " + shorten(errorBody));
            }
            return readStream(conn.getInputStream());
        } catch (AIServiceException e) {
            throw e;
        } catch (Exception e) {
            // UnknownHostException (no internet), SocketTimeoutException, etc.
            throw new AIServiceException("Network problem: "
                    + e.getClass().getSimpleName(), e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private String readStream(InputStream stream) throws java.io.IOException {
        if (stream == null) {
            return "";
        }
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        String result = "";
        String line = reader.readLine();
        while (line != null) {
            result += line + "\n";
            line = reader.readLine();
        }
        reader.close();
        return result;
    }

    private String shorten(String text) {
        String oneLine = text.replace("\n", " ").trim();
        return oneLine.length() > 150 ? oneLine.substring(0, 150) + "..." : oneLine;
    }

    // ---------------- JSON with String methods only ----------------

    // Finds "choices", then the first "content" key after it, then reads
    // that key's quoted string value character by character, undoing JSON
    // escapes like \n and \".
    private String extractReplyText(String json) throws AIServiceException {
        int start = json.indexOf("\"choices\"");
        if (start < 0) {
            throw new AIServiceException("Unexpected AI reply (no choices)");
        }
        int keyPos = json.indexOf("\"content\"", start);
        if (keyPos < 0) {
            throw new AIServiceException("Unexpected AI reply (no content)");
        }
        int colon = json.indexOf(':', keyPos + 9);
        if (colon < 0) {
            throw new AIServiceException("Unexpected AI reply (bad content)");
        }
        // Skip spaces after ':' - the value must start with a quote.
        int openQuote = colon + 1;
        while (openQuote < json.length() && json.charAt(openQuote) == ' ') {
            openQuote++;
        }
        if (openQuote >= json.length() || json.charAt(openQuote) != '"') {
            throw new AIServiceException("AI reply had no text (content is empty)");
        }

        String result = "";
        int i = openQuote + 1;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == '"') {
                return result;                 // closing quote = end of the value
            }
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(i + 1);
                if (next == 'n') { result += '\n'; }
                else if (next == 't') { result += ' '; }
                else if (next == 'r') { /* skip */ }
                else if (next == 'u' && i + 5 < json.length()) {
                    String hex = json.substring(i + 2, i + 6);
                    result += (char) Integer.parseInt(hex, 16);
                    i += 4;
                } else {
                    result += next;            // \" \\ \/
                }
                i += 2;
            } else {
                result += c;
                i++;
            }
        }
        throw new AIServiceException("Unexpected AI reply (text not closed)");
    }

    // Makes user text safe to put inside a JSON string.
    private String escapeJson(String text) {
        String result = "";
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') result += "\\\"";
            else if (c == '\\') result += "\\\\";
            else if (c == '\n') result += "\\n";
            else if (c == '\r') result += "\\r";
            else if (c == '\t') result += "\\t";
            else if (c < 0x20) result += " ";
            else result += c;
        }
        return result;
    }
}
