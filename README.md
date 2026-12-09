# WIX1002-Knights-of-Bali
Greetings, my liege! We are known as the "Knights of Bali", an ensemble of 4 courageous warriors hailing from the course WIX1002, Universiti Malaya. This is the main repository for our group's web development. All source codes and files are shown with each members contribution.

Our app is **Subak**, named after Bali's cooperative rice-terrace water system: people working together to keep the island clean. Photograph a dirty spot and it appears on the island map, join a clean-up event, earn the points the organizer set, and rise through five Balinese tiers (Canang, Penjor, Subak, Barong, Naga Basuki).

## How to run

Run every command from the project root, in this order.

**1. Compile the Java backend**

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
```

**2. Start the backend** (keep this window open - it serves `http://localhost:8080` and the console menu)

```
java -cp backend/out Main
```

**3. Open the app**

Open `http://localhost:8080/` in a browser. The backend serves the Subak web app (phone, tablet and desktop layouts) from `frontend/web/`; it is the only frontend. On Windows, `Run Knights of Bali.bat` does steps 1-3 for you; on macOS, `Run Subak.command`.

**4. AI Waste Sorter (optional but recommended)**

Copy `config.example.txt` to `config.txt` in the project root and paste an ILMU API key (`API_KEY=sk-...`). `config.txt` is gitignored and must never be committed. Without it, the app still runs and the AI Sorter shows the offline `FALLBACK|` Bali sorting advice.

**5. Shared data between users (Supabase, on by default)**

Every computer running the app syncs with the team's Supabase project (public URL + key in `config.example.txt`), so all users share one map, event list and leaderboard; changes from other machines appear within about 5 seconds. It keeps working offline and catches up when the network returns. Profile pictures, event points/status, streaks and event posters need the extra columns from `docs/supabase/migration-subak.sql` (run once in the Supabase SQL Editor). To turn sync off, put `SUPABASE_URL=` in `config.txt`. Details: `docs/supabase/setup.md`.

**6. Install on a phone and use offline (optional, for demos)**

Subak is an installable web app (`manifest.webmanifest` + service worker `sw.js`). After one visit it keeps the app and the last data it showed, so it still opens offline. Phones only install it over HTTPS, so expose the local server through a free Cloudflare quick tunnel:

```
brew install cloudflared
cloudflared tunnel --url http://localhost:8080
```

Open the printed `https://…trycloudflare.com` address on the phone, then choose **Install the app** in the avatar menu (Android) or **Share → Add to Home Screen** (iPhone). The address is public while the tunnel runs: stop it with Ctrl+C after the demo.

Notes:
- `data/*.txt` is created automatically on first save and is gitignored, so the repository always starts from a clean state.
- Web app details: `frontend/web/README.md`. The interface is available in English, Bahasa Melayu, 中文 and தமிழ் (picker next to the avatar, top left).
- A fresh clone has no accounts (`data/` is gitignored): register in the app first, or set up the demo accounts as described in `README.txt`.
