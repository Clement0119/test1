# DEPLOYMENT.md — Running Knights of Bali on a small cloud VM

For evaluators or anyone who wants the app reachable beyond one demo
machine. The app itself stays 100% WIX1002-compliant (pure Java, plain
arrays, `.txt` persistence, no external libraries); everything below uses
only the JDK and the OS.

## 1. What you need

- A small Linux VM (1 vCPU / 1 GB is plenty), e.g. the cheapest tier of any
  cloud provider. Ubuntu 22.04+ assumed below.
- JDK 17 or newer installed (`sudo apt install openjdk-17-jdk-headless`).
- The project folder copied to the VM, e.g. `/opt/knights-of-bali`.
- The `data/` folder from your demo machine if you want the seeded users
  and history (see §5 Backups).

## 2. Compile and run

From the project root (`/opt/knights-of-bali`):

```bash
mkdir -p backend/out
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main
```

`Main` starts the API server on port **8080**, serves the web frontend at
`http://<vm-ip>:8080/`, and shows the Scanner text menu in the same
terminal. For a headless VM, run it under `nohup` (or `tmux`) so it
survives closing your SSH session:

```bash
nohup java -cp backend/out Main > server.log 2>&1 &
echo $! > server.pid        # later: kill $(cat server.pid)
```

When the keyboard has no input (nohup), the menu stops by itself and the
server keeps running until you kill the process — this is by design.

## 3. config.txt (required for public binding)

`Main` reads `config.txt` from the working directory. Copy the template
and edit it:

```bash
cp config.example.txt config.txt
```

Two keys matter for deployment:

```text
SERVER_HOST=0.0.0.0
API_KEY=<your AI provider key>
```

- **`SERVER_HOST=0.0.0.0`** binds the server to every network interface so
  phones and laptops on the internet/LAN can open `http://<vm-ip>:8080/`.
  The default (key absent or `localhost`) keeps the app private to the VM.
  **This switch also turns the auth mode on**: while bound to anything
  other than localhost, every state-changing API call requires a valid
  session `token=` — the legacy bare `userId=` parameter is only accepted
  on a localhost bind (local demos, ConsoleMenu, SmokeTest).
- **`API_KEY`** enables the AI Waste Sorter; with it missing/blank the app
  still runs and AI answers fall back to the built-in offline advice
  (`AIServiceException` path — a graded requirement, not a failure).
- Never commit `config.txt` (it is gitignored; `config.example.txt` is the
  shared template with `API_KEY=PASTE_YOUR_KEY_HERE`).

## 4. Firewall / port

Open TCP 8080 in the VM firewall and the provider's security group:

```bash
sudo ufw allow 8080/tcp
```

If you put the app behind a reverse proxy (§6), open 80/443 instead and
keep 8080 bound to localhost.

## 5. Backups

All user data lives in the `data/` folder as plain `.txt` files
(`users.txt`, `spots.txt`, `events.txt`, `logs.txt`, `ai_log.txt`,
`cleanup_report.txt`, plus `data/photos/`) and is reloaded into the arrays
on every restart. Back up = copy the folder:

```bash
tar czf backup-$(date +%F).tar.gz data/
```

Passwords inside `users.txt` are salted SHA-256 hashes, so a leaked backup
does not leak plaintext passwords. Sessions are memory-only: a restart
logs everyone out — that is the safe default, not a bug.

## 6. HTTPS — honest note

The Java app speaks plain HTTP by design (no external libraries allowed).
For anything beyond the hackathon demo, put a reverse proxy such as
**Caddy or nginx in front** of the app and terminate TLS there:

```text
browser --HTTPS--> reverse proxy (port 443) --HTTP--> localhost:8080
```

That keeps TLS outside the Java code, so the WIX1002 "no external
libraries" rule stays intact. With Caddy it is roughly:

```caddyfile
example.com {
    reverse_proxy localhost:8080
}
```

(Caddy fetches certificates automatically; nginx needs certbot.) Then set
`SERVER_HOST=localhost` in `config.txt` so the Java port itself stays
private and only the proxy is exposed. For the hackathon demo, plain HTTP
on 8080 is acceptable.

## 7. Quick health check

After starting the server:

```bash
curl http://localhost:8080/api/leaderboard     # OK or EMPTY
curl "http://localhost:8080/api/login?userId=U001&password=demo123"
# -> OK|ROLE|U001|Name|Points|Level|Badge|<token>
```

The last field of the login reply is the session token; every
state-changing call must carry it as `token=` while the server is bound
to `0.0.0.0`. See `API_CONTRACT.md` for the full list.
