// ==================== api.js ====================
// The ONLY place in the web client that talks to the Java backend.
// One method per endpoint in API_CONTRACT.md.
//
// Rules followed here:
//   * Zero business logic — we build URLs and hand back the raw reply text.
//     JS never computes points, levels, badges, capacity or permissions.
//   * Every parameter value is URL-encoded with encodeURIComponent.
//   * /api/askAI can legitimately take ~38 s, so the timeout is generous
//     (90 s); every method resolves instead of
//     rejecting, and a network failure resolves to the exact friendly
//     ERROR line below, so no caller ever sees an exception.
//   * Multi-line list replies (leaderboard, spots, events) are returned
//     raw; KOB.api.lines() splits them for the pages that render them.
//
// Load order: this file must come before js/app.js in index.html.

"use strict";

var KOB = KOB || {};

KOB.api = (function () {

  // Exact message required by frontend/AGENTS.md when the server is down.
  var OFFLINE =
    "ERROR|Cannot connect to Java Backend. Please start Main.java first!";

  // askAI / verifyPhoto can take ~38 s; the client allows 90 s.
  var TIMEOUT_MS = 90000;

  // ---------- transport ----------

  function get(queryString) {
    // A stale server on 8080 (no /api context) answers "No context found"
    // with HTTP 404 — that is just another kind of unreachable backend.
    return fetch("/api/" + queryString, { cache: "no-store" })
      .then(function (response) {
        if (!response.ok) {
          return OFFLINE;
        }
        noteSource(response);
        return response.text();
      })
      .catch(function () {
        return OFFLINE;
      });
  }

  // The service worker (sw.js) answers read-only calls from its saved
  // copy when Java cannot be reached, marked X-KOB-Offline: 1. The page
  // is told either way so it can show or hide the offline note.
  var servedOffline = false;
  function noteSource(response) {
    var offline = response.headers.get("X-KOB-Offline") === "1";
    if (offline === servedOffline) { return; }
    servedOffline = offline;
    window.dispatchEvent(new Event(offline ? "kob:offline" : "kob:online"));
  }

  function getWithTimeout(queryString) {
    var controller = typeof AbortController === "function"
      ? new AbortController()
      : null;
    var guard = controller
      ? setTimeout(function () { controller.abort(); }, TIMEOUT_MS)
      : null;
    return fetch("/api/" + queryString,
      controller ? { cache: "no-store", signal: controller.signal } : { cache: "no-store" })
      .then(function (response) {
        if (!response.ok) { return OFFLINE; }
        return response.text();
      })
      .catch(function () { return OFFLINE; })
      .then(function (reply) {
        if (guard) { clearTimeout(guard); }
        return reply;
      });
  }

  // POST /api/photo?token=… with the raw JPEG/PNG bytes in the body; also
  // used by logout, whose empty body nobody reads.
  function post(queryString, bytes) {
    return fetch("/api/" + queryString, {
      method: "POST",
      cache: "no-store",
      headers: { "Content-Type": "application/octet-stream" },
      body: bytes
    })
      .then(function (response) {
        if (!response.ok) { return OFFLINE; }
        return response.text();
      })
      .catch(function () {
        return OFFLINE;
      });
  }

  // ---------- URL building ----------

  function enc(value) {
    return encodeURIComponent(value === null || value === undefined ? "" : value);
  }

  // Up to 6 decimals, no trailing zeros, always a dot — matches the backend
  // Num() ("0.######", invariant culture) so Java parses the same text.
  function num(value) {
    return String(parseFloat(Number(value).toFixed(6)));
  }

  // A picked location is sent only when it exists; 0|0 means "unknown" in
  // the protocol, so an all-zero point is dropped exactly like the backend
  // GeoPoint.Unknown overload.
  function pointParams(point) {
    if (!point) { return ""; }
    var lat = Number(point.lat);
    var lng = Number(point.lng);
    if (!isFinite(lat) || !isFinite(lng) || (lat === 0 && lng === 0)) {
      return "";
    }
    return "&lat=" + num(lat) + "&lng=" + num(lng);
  }

  // ---------- auth helpers ----------

  // The exact line the backend answers a bad, missing or expired token with
  // (API_CONTRACT.md). Every state-changing call passes its reply through
  // watchAuth so the whole app hears "session over" in one place.
  var SESSION_REQUIRED =
    "ERROR|UnauthorizedAccessException|Session expired or not logged in - please login again";

  // True when a reply means "your token is gone: log in again".
  function isSessionOver(reply) {
    return String(reply) === SESSION_REQUIRED;
  }

  // Pages register here to be told when a session ends (app.js logs out and
  // shows the sign-in screen). Returning the reply lets callers keep their
  // own error handling for every other case.
  var sessionListeners = [];

  function watchAuth(promise) {
    return promise.then(function (reply) {
      if (isSessionOver(reply)) {
        sessionListeners.forEach(function (fn) { fn(); });
      }
      return reply;
    });
  }

  // ---------- endpoints (one method each, replies raw) ----------

  // GET /api/login?userId=U001&password=...
  // -> OK|ROLE|UserID|Name|Points|Level|Badge|Token|TierNumber|TierName|AvatarPhoto
  function login(userId, password) {
    return get("login?userId=" + enc(userId) + "&password=" + enc(password));
  }

  // GET /api/me?token=...  -> the same profile line as login
  // (…|Avatar|StreakDays|Multiplier|LitToday), for a remembered session.
  function me(token) {
    return watchAuth(get("me?token=" + enc(token)));
  }

  // GET /api/register?name=...&role=LOCAL&password=...
  // -> OK|U005|Registered successfully
  function register(name, role, password) {
    return get("register?name=" + enc(name) +
      "&role=" + enc(role) +
      "&password=" + enc(password));
  }

  // POST /api/logout?token=...  -> OK|Logged out
  // Also OK for an unknown token, so it is safe after a backend restart.
  function logout(token) {
    return post("logout?token=" + enc(token), new Uint8Array(0));
  }

  // GET /api/leaderboard
  // -> Rank|Name|Role|Points|Level|Badge|Tier|AvatarPhoto (one per line) or EMPTY
  function leaderboard() {
    return get("leaderboard");
  }

  // GET /api/spots
  // -> BIN|id|area|desc|bins|NONE|lat|lng
  //    DIRTY|id|area|desc|reporter|status|photo|lat|lng   (one per line) or EMPTY
  function spots() {
    return get("spots");
  }

  // GET /api/addBin?token=...&area=...&desc=...&bins=...[&lat&lng]  (Gov)
  // -> OK|S005|Bin spot added
  function addBin(token, area, desc, bins, point) {
    return watchAuth(get("addBin?token=" + enc(token) +
      "&area=" + enc(area) +
      "&desc=" + enc(desc) +
      "&bins=" + enc(bins) +
      pointParams(point)));
  }

  // GET /api/reportDirty?token=...&area=...&desc=...[&photo&lat&lng]
  // -> OK|S009|Dirty spot reported
  function reportDirty(token, area, desc, photo, point) {
    return watchAuth(get("reportDirty?token=" + enc(token) +
      "&area=" + enc(area) +
      "&desc=" + enc(desc) +
      (photo ? "&photo=" + enc(photo) : "") +
      pointParams(point)));
  }

  // GET /api/verifyPhoto?token=...&name=...
  // -> OK|rubbish|what the AI saw  /  OK|clean|why  /  OK|unsure|why
  //    FALLBACK|offline text (the report is still allowed)
  function verifyPhoto(token, photoName) {
    return watchAuth(getWithTimeout("verifyPhoto?token=" + enc(token) +
      "&name=" + enc(photoName)));
  }

  // GET /api/describePhoto?token=...&name=...&lang=ms
  // -> OK|one or two sentences about the litter in the photo
  //    FALLBACK|offline text (the user types the description instead)
  function describePhoto(token, photoName, lang) {
    return watchAuth(getWithTimeout("describePhoto?token=" + enc(token) +
      "&name=" + enc(photoName) + "&lang=" + enc(lang || "en")));
  }

  // GET /api/setAvatar?token=...&photo=U001_1732000123.jpg  (blank clears)
  // -> OK|Avatar updated
  function setAvatar(token, photoName) {
    return watchAuth(get("setAvatar?token=" + enc(token) +
      "&photo=" + enc(photoName || "")));
  }

  // GET /api/cleanSpot?token=...&spotId=...&photo=...  (Gov)
  // -> OK|Spot marked CLEANED
  function cleanSpot(token, spotId, photo) {
    return watchAuth(get("cleanSpot?token=" + enc(token) +
      "&spotId=" + enc(spotId) +
      "&photo=" + enc(photo)));
  }

  // POST /api/photo?token=..., body = raw jpg/png bytes (max 5 MB).
  // -> OK|S002_1732000123.jpg (the stored name for reportDirty/cleanSpot)
  function uploadPhoto(token, bytes) {
    if (!bytes || bytes.length === 0) {
      return Promise.resolve("ERROR|InvalidInput|Empty photo");
    }
    return watchAuth(post("photo?token=" + enc(token), bytes));
  }

  // GET /api/photo?name=... -> raw image bytes. Resolves to a Blob whose
  // type is the image MIME (image/jpeg or image/png), or null when the
  // photo is missing or the backend is down — the same "never throws"
  // promise as a photo fetch. NOTE: the backend always answers 200
  // and reports a missing photo as an "ERROR|..." text body, so the body
  // is sniffed, not the status code.
  function downloadPhoto(fileName) {
    if (!fileName) { return Promise.resolve(null); }
    return fetch("/api/photo?name=" + enc(fileName), { cache: "no-store" })
      .then(function (response) {
        var type = response.headers.get("Content-Type") || "";
        if (type.indexOf("image/") !== 0) { return null; }
        return response.blob();
      })
      .catch(function () {
        return null;
      });
  }

  // Same endpoint as downloadPhoto, as a URL an <img> can load directly
  // (the detail sheet uses it). The name is encoded here, never by callers.
  function photoUrl(fileName) {
    return "/api/photo?name=" + enc(fileName);
  }

  // GET /api/events
  // -> EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|OrganizerID|Status or EMPTY
  function events() {
    return get("events");
  }

  // GET /api/createEvent?token=...&title=...&category=...&date=...&maxCap=20[&lat&lng][&points=40]
  // -> OK|E004|Event created   (Organizer only; points 0-200, Java checks)
  // poster (optional): a photo name returned by uploadPhoto.
  function createEvent(token, title, category, date, maxCap, point, points, poster) {
    return watchAuth(get("createEvent?token=" + enc(token) +
      "&title=" + enc(title) +
      "&category=" + enc(category) +
      "&date=" + enc(date) +
      "&maxCap=" + enc(maxCap) +
      pointParams(point) +
      (points === undefined || points === null || points === "" ? "" : "&points=" + enc(points)) +
      (poster ? "&poster=" + enc(poster) : "")));
  }

  // GET /api/setEventPoster?token=...&eventId=E001&photo=U002_1.jpg
  // -> OK|Poster updated  (blank photo removes it; organizer only)
  function setEventPoster(token, eventId, photoName) {
    return watchAuth(get("setEventPoster?token=" + enc(token) +
      "&eventId=" + enc(eventId) + "&photo=" + enc(photoName || "")));
  }

  // GET /api/favoriteEvent?token=...&eventId=E001&on=true -> OK|ADDED / OK|REMOVED
  function favoriteEvent(token, eventId, on) {
    return watchAuth(get("favoriteEvent?token=" + enc(token) +
      "&eventId=" + enc(eventId) + "&on=" + (on ? "true" : "false")));
  }

  // GET /api/favorites?token=... -> OK|E001,E003  (OK|NONE when none)
  function favorites(token) {
    return watchAuth(get("favorites?token=" + enc(token)));
  }

  // GET /api/setEventPoints?token=...&eventId=...&points=60
  // -> OK|Event points set to 60   (that event's organizer only)
  function setEventPoints(token, eventId, points) {
    return watchAuth(get("setEventPoints?token=" + enc(token) +
      "&eventId=" + enc(eventId) + "&points=" + enc(points)));
  }

  // GET /api/completeEvent?token=...&eventId=...
  // -> OK|Event completed|PaidCount|Points
  function completeEvent(token, eventId) {
    return watchAuth(get("completeEvent?token=" + enc(token) +
      "&eventId=" + enc(eventId)));
  }

  // GET /api/tiers -> Tier|Name|MinLevel|MaxLevel|Meaning|Reward (5 lines)
  function tiers() {
    return get("tiers");
  }

  // GET /api/joinEvent?token=...&eventId=...
  // -> OK|Joined event!
  function joinEvent(token, eventId) {
    return watchAuth(get("joinEvent?token=" + enc(token) +
      "&eventId=" + enc(eventId)));
  }

  // GET /api/logTrash?token=...&eventId=...&type=Plastic&weight=4.5
  // -> OK|45|Level 1|Bali Scout  (4.5 kg = 45 pts, Java's arithmetic)
  function logTrash(token, eventId, type, weight) {
    return watchAuth(get("logTrash?token=" + enc(token) +
      "&eventId=" + enc(eventId) +
      "&type=" + enc(type) +
      "&weight=" + num(weight)));
  }

  // GET /api/askAI?item=...&lang=ms
  // -> OK|advice  or  FALLBACK|offline advice
  function askAI(item, lang) {
    return getWithTimeout("askAI?item=" + enc(item) + "&lang=" + enc(lang || "en"));
  }

  // GET /api/pendingCount  -> OK|3  (the Gov alert banner)
  function pendingCount() {
    return get("pendingCount");
  }

  // GET /api/report?token=...  -> OK|line1|line2|line3  (Organizer only)
  function report(token) {
    return watchAuth(get("report?token=" + enc(token)));
  }

  // Registers a "the session is over" listener (app.js is the only one).
  function onSessionExpired(listener) {
    if (typeof listener === "function") { sessionListeners.push(listener); }
  }

  return {
    OFFLINE: OFFLINE,
    onSessionExpired: onSessionExpired,
    login: login,
    me: me,
    setEventPoster: setEventPoster,
    favoriteEvent: favoriteEvent,
    favorites: favorites,
    setEventPoints: setEventPoints,
    completeEvent: completeEvent,
    tiers: tiers,
    register: register,
    logout: logout,
    leaderboard: leaderboard,
    spots: spots,
    addBin: addBin,
    reportDirty: reportDirty,
    verifyPhoto: verifyPhoto,
    describePhoto: describePhoto,
    setAvatar: setAvatar,
    cleanSpot: cleanSpot,
    uploadPhoto: uploadPhoto,
    downloadPhoto: downloadPhoto,
    photoUrl: photoUrl,
    events: events,
    createEvent: createEvent,
    joinEvent: joinEvent,
    logTrash: logTrash,
    askAI: askAI,
    pendingCount: pendingCount,
    report: report
  };
})();

// ---------- pipe-protocol helpers ----------
// Shared by every page (app.js session, map.js pins, later phases).
// The raw reply text stays the single source of truth; these only read it.

// The friendly offline line — pages compare against it to show the banner.
KOB.fetchOffline = KOB.api.OFFLINE;

// Splits "OK|ROLE|USERID|NAME|POINTS|LEVEL|BADGE" into fields.
KOB.fields = function (reply) {
  return String(reply).split("|");
};

KOB.isOk = function (reply) {
  return String(reply).indexOf("OK|") === 0;
};

KOB.isFallback = function (reply) {
  return String(reply).indexOf("FALLBACK|") === 0;
};

// The human-readable message of an ERROR|Name|Message reply.
KOB.errorMessage = function (reply) {
  var parts = KOB.fields(reply);
  if (parts.length >= 3) { return parts.slice(2).join("|"); }
  // The offline reply has no error name: ERROR|message.
  if (parts.length === 2 && parts[0] === "ERROR") { return parts[1]; }
  return reply;
};

// A multi-line list reply as records: one per line, blank lines dropped,
// and EMPTY / ERROR| replies read as zero records.
KOB.lines = function (reply) {
  var text = String(reply);
  if (text === "" || text === "EMPTY" || text.indexOf("ERROR|") === 0) {
    return [];
  }
  return text.split(/\r?\n/).filter(function (line) {
    return line.trim() !== "";
  });
};

// The message half of OK|…|message, FALLBACK|message — the text Java
// wants shown after the fields have been read.
KOB.apiMessage = function (reply) {
  var parts = KOB.fields(reply);
  return parts.slice(1).join("|");
};
