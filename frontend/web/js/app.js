// ==================== app.js ====================
// Page router + session for the Subak web client (Knights of Bali).
//
// Thin client: JS never computes points, levels,
// badges or permissions — every value on screen is echoed from the Java
// backend's pipe protocol. The session holds what /api/login reported and
// is refreshed by asking /api/me with the token, never by counting locally.
//
// Routing is hash-based, so reload deep-links back to the same tab and the
// browser back button walks the tab history. Every backend call goes through
// js/api.js (KOB.api, the Phase 3 pipe-protocol layer); the pipe helpers
// KOB.fields / KOB.isOk / KOB.errorMessage / KOB.lines live there too.
// Later pages (js/map.js, js/events.js, ...) add themselves to KOB.pages.

"use strict";

var KOB = KOB || {};

// ---------- session: exactly what Java reported, nothing more ----------

KOB.session = {
  userId: "",
  role: "",
  name: "",
  points: 0,
  level: 0,
  badge: "",
  token: "",
  // Subak tier, as Java reported it at login (never computed here).
  tierNumber: 0,
  tierName: "",
  // Profile picture file name in data/photos/ ("" = pixel avatar).
  avatar: "",
  // Daily streak as Java reported it: days in a row with a trash log,
  // today's points multiplier, and whether today's fire is already lit.
  streakDays: 0,
  multiplier: 1,
  litToday: false,

  isLoggedIn: function () { return this.token !== ""; },
  isGov: function () { return this.role === "GOV"; },
  isOrganizer: function () { return this.role === "ORGANIZER"; },

  // The remember-me snapshot: the profile fields exactly as Java reported
  // them (the token itself is stored separately, never inside this).
  profile: function () {
    return {
      userId: this.userId,
      role: this.role,
      name: this.name,
      points: this.points,
      level: this.level,
      badge: this.badge,
      tierNumber: this.tierNumber,
      tierName: this.tierName,
      avatar: this.avatar,
      streakDays: this.streakDays,
      multiplier: this.multiplier,
      litToday: this.litToday
    };
  },

  // Reads the profile line shared by /api/login and /api/me:
  // OK|ROLE|UserID|Name|Points|Level|Badge|Token|TierNumber|TierName|Avatar
  //   |StreakDays|Multiplier|LitToday
  read: function (reply) {
    var f = KOB.fields(reply);
    this.role = f[1];
    this.userId = f[2];
    this.name = f[3];
    this.points = parseInt(f[4], 10) || 0;
    this.level = parseInt(f[5], 10) || 0;
    this.badge = f[6] || "";
    this.token = f[7] || this.token;
    this.tierNumber = parseInt(f[8], 10) || 0;
    this.tierName = f[9] || "";
    this.avatar = f[10] || "";
    this.streakDays = parseInt(f[11], 10) || 0;
    this.multiplier = parseInt(f[12], 10) || 1;
    this.litToday = f[13] === "YES";
  },

  // Loads the profile from the backend
  // (OK|ROLE|UserID|Name|Points|Level|Badge|Token|TierNumber|TierName|Avatar).
  // Resolves to null on
  // success, or the reply text on failure.
  login: function (userId, password) {
    var self = this;
    return KOB.api.login(userId, password).then(function (reply) {
      if (!KOB.isOk(reply)) { return reply; }
      self.read(reply);
      return null;
    });
  },

  // Re-reads points/level/badge/streak after any action that can change
  // them, through /api/me with the session token (no password needed,
  // so it also works after "remember me" restored the session). A dead
  // token is reported by watchAuth, which logs the user out.
  refresh: function () {
    if (!this.isLoggedIn()) { return Promise.resolve(null); }
    var self = this;
    return KOB.api.me(this.token).then(function (reply) {
      if (!KOB.isOk(reply)) { return reply; }
      self.read(reply);
      return null;
    });
  },

  logout: function () {
    this.userId = "";
    this.role = "";
    this.name = "";
    this.points = 0;
    this.level = 0;
    this.badge = "";
    this.token = "";
    this.tierNumber = 0;
    this.tierName = "";
    this.avatar = "";
    this.streakDays = 0;
    this.multiplier = 1;
    this.litToday = false;
  }
};

// "Remember me on this device": the remembered secret is the login token
// (plus the profile fields it resolved to, so the header renders before
// the first network answer). A restart of the backend empties the session
// store: the token no longer resolves, the app falls back to the Welcome
// screen with a "please sign in" message — the safe default.
KOB.store = {
  KEY: "kob.token",
  PROFILE_KEY: "kob.profile",

  // The remembered token and profile (or null when nothing is stored).
  load: function () {
    try {
      var token = (localStorage.getItem(KOB.store.KEY) || "").trim();
      if (token === "") { return null; }
      var profile = null;
      try { profile = JSON.parse(localStorage.getItem(KOB.store.PROFILE_KEY) || "null"); }
      catch (e) { profile = null; }
      return { token: token, profile: profile };
    } catch (e) { return null; }
  },

  save: function (token, profile) {
    try {
      localStorage.setItem(KOB.store.KEY, token);
      localStorage.setItem(KOB.store.PROFILE_KEY, JSON.stringify(profile));
    } catch (e) { /* private mode: never block a login over this */ }
  },

  clear: function () {
    try {
      localStorage.removeItem(KOB.store.KEY);
      localStorage.removeItem(KOB.store.PROFILE_KEY);
    } catch (e) { }
  }
};

// Restores the session from the remembered token. Returns true when the
// profile is back (either from the cache while the check runs, or from
// the reply itself); false when the token is no longer any good.
KOB.restoreSession = function (saved) {
  var profile = saved.profile || {};
  KOB.session.token = saved.token;
  KOB.session.userId = profile.userId || "";
  KOB.session.role = profile.role || "";
  KOB.session.name = profile.name || "";
  KOB.session.points = parseInt(profile.points, 10) || 0;
  KOB.session.level = parseInt(profile.level, 10) || 0;
  KOB.session.badge = profile.badge || "";
  KOB.session.tierNumber = parseInt(profile.tierNumber, 10) || 0;
  KOB.session.tierName = profile.tierName || "";
  KOB.session.avatar = profile.avatar || "";
  KOB.session.streakDays = parseInt(profile.streakDays, 10) || 0;
  KOB.session.multiplier = parseInt(profile.multiplier, 10) || 1;
  KOB.session.litToday = profile.litToday === true;
};

// ---------- router ----------

KOB.TABS = ["profile", "map", "events", "leaderboard"];

KOB.TAB_TITLES = {
  profile: "Profile", map: "Map", events: "Events", leaderboard: "Leaderboard"
};

// Old links still land somewhere sensible. The AI sorter now lives on the
// map ("Sort waste"), so #sort / #ai open the map.
KOB.TAB_ALIASES = { eco: "profile", me: "profile", ai: "map", sort: "map" };

// Hooks for later phases: { tab: { onShow: function } }.
KOB.pages = {};

KOB.showScreen = function (id) {
  ["welcome", "signin", "register", "splash", "app"].forEach(function (name) {
    document.getElementById("screen-" + name).hidden = (name !== id);
  });
};

KOB.showTab = function (tab) {
  if (KOB.TAB_ALIASES[tab]) { tab = KOB.TAB_ALIASES[tab]; }
  if (KOB.TABS.indexOf(tab) === -1) { tab = "map"; }
  KOB.closeAccountMenu();
  if (!KOB.session.isLoggedIn()) { KOB.showScreen("welcome"); return; }

  // A real tab change gets one cross-fade, done by the browser's view
  // transition (css/app.css ::view-transition-old/new(pages)). The CSS
  // animation is the fallback; reduced motion takes it too.
  var fromApp = !document.getElementById("screen-app").hidden;
  var changing = fromApp && KOB.currentTab && KOB.currentTab !== tab;
  var still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var visible = document.visibilityState === "visible";
  if (changing && !still && visible && typeof document.startViewTransition === "function") {
    var swap = document.startViewTransition(function () { KOB.renderTab(tab); });
    // A hidden tab aborts the transition; that is fine, not an error.
    if (swap && swap.finished && swap.finished.catch) { swap.finished.catch(function () {}); }
    return;
  }
  KOB.renderTab(tab);
};

// The actual swap. Rendering only ever happens inside startViewTransition,
// so the browser can snapshot the old page and the new one.
KOB.renderTab = function (tab) {
  KOB.showScreen("app");
  KOB.TABS.forEach(function (name) {
    document.getElementById("page-" + name).hidden = (name !== tab);
  });

  // The map is full-bleed: its page owns the whole area under the header,
  // so the shared 24 px padding and page scrolling step aside for it.
  var pagesEl = document.getElementById("pages");
  pagesEl.classList.toggle("is-map", tab === "map");
  pagesEl.scrollTop = 0;

  document.querySelectorAll(".nav-item").forEach(function (item) {
    if (item.getAttribute("data-tab") === tab) {
      item.setAttribute("aria-current", "page");
    } else {
      item.removeAttribute("aria-current");
    }
  });

  KOB.currentTab = tab;
  document.getElementById("tab-title").textContent = KOB.t(KOB.TAB_TITLES[tab]);
  document.title = KOB.t(KOB.TAB_TITLES[tab]) + " — Subak";

  var page = KOB.pages[tab];
  if (page && typeof page.onShow === "function") { page.onShow(); }
};

KOB.route = function () {
  if (!KOB.session.isLoggedIn()) { KOB.showScreen("welcome"); return; }
  var tab = (location.hash || "#map").replace("#", "");
  KOB.showTab(tab);
};

// Logs the user out because the backend rejected the token (expired after
// 24 h, revoked, or the server restarted — sessions are memory-only).
// Called from js/api.js's watchAuth, so every page gets it for free.
KOB.sessionExpired = function () {
  if (!KOB.session.isLoggedIn()) { return; }
  KOB.store.clear();
  KOB.session.logout();
  location.hash = "";
  KOB.showScreen("welcome");
  KOB.showError("welcome-problem",
    "Your session expired — please sign in again.");
};

// ---------- app header / profile card ----------

KOB.ROLE_NAMES = {
  LOCAL: "Local volunteer", TOURIST: "Tourist volunteer",
  ORGANIZER: "Event organizer", GOV: "Government employee"
};

KOB.roleName = function (role) {
  return KOB.ROLE_NAMES[role] ? KOB.t(KOB.ROLE_NAMES[role]) : (role || "");
};

KOB.renderUser = function () {
  var s = KOB.session;
  document.getElementById("head-user").textContent = s.name;
  document.getElementById("head-avatar").innerHTML = KOB.ui.avatar(s.role, s.userId, s.avatar);
  document.getElementById("profile-avatar").innerHTML = KOB.ui.avatar(s.role, s.userId, s.avatar);
  document.getElementById("avatar-remove").hidden = !s.avatar;
  document.getElementById("me-name").textContent = s.name;
  document.getElementById("me-id").textContent = s.userId;
  document.getElementById("me-role").textContent = KOB.roleName(s.role);

  // Role-specific controls are presentation only; the backend remains the
  // authority. The sheet's "Mark cleaned" door is checked per sheet in
  // map.js, so it follows the 5 s refresh too.
  document.getElementById("map-addbin").hidden = !s.isGov();
  document.getElementById("organizer-panel").hidden = !s.isOrganizer();
  document.getElementById("create-open").hidden = !s.isOrganizer();

  if (KOB.ecoView && KOB.ecoView.renderCard) { KOB.ecoView.renderCard(); }
};

// ---------- the avatar menu: user ID, switch account, log out ----------

KOB.closeAccountMenu = function () {
  var menu = document.getElementById("account-menu");
  var button = document.getElementById("account-btn");
  if (!menu || menu.hidden) { return; }
  menu.hidden = true;
  button.setAttribute("aria-expanded", "false");
};

KOB.bindAccountMenu = function () {
  var menu = document.getElementById("account-menu");
  var button = document.getElementById("account-btn");
  button.addEventListener("click", function (e) {
    e.stopPropagation();
    var open = menu.hidden;
    menu.hidden = !open;
    button.setAttribute("aria-expanded", open ? "true" : "false");
    if (open) { document.getElementById("btn-switch").focus(); }
  });
  menu.addEventListener("click", function (e) { e.stopPropagation(); });
  document.addEventListener("click", KOB.closeAccountMenu);
  document.addEventListener("keydown", function (e) {
    if (e.key === "Escape" && !menu.hidden) {
      KOB.closeAccountMenu();
      button.focus();
    }
  });
};

KOB.openMain = function () {
  KOB.renderUser();
  location.hash = "#map";
  KOB.showTab("map");
};

// Java stores event dates as yyyy-mm-dd; show them the reader's way.
KOB.eventDate = function (text, withYear) {
  var date = new Date(String(text) + "T00:00:00");
  if (isNaN(date.getTime())) { return text || ""; }
  var options = withYear
    ? { day: "numeric", month: "short", year: "numeric" }
    : { weekday: "short", day: "numeric", month: "short" };
  return new Intl.DateTimeFormat(KOB.i18n.locale(), options).format(date);
};

KOB.showError = function (elementId, message) {
  var el = document.getElementById(elementId);
  el.textContent = message;
  el.hidden = false;
};

KOB.hideError = function (elementId) {
  var el = document.getElementById(elementId);
  el.textContent = "";
  el.hidden = true;
};

// ---------- auth flows ----------

KOB.bindAuth = function () {
  document.getElementById("btn-tosignin").addEventListener("click", function () {
    KOB.hideError("welcome-problem");
    location.hash = "";
    KOB.showScreen("signin");
    document.getElementById("signin-id").focus();
  });

  document.getElementById("link-toregister").addEventListener("click", function (e) {
    e.preventDefault();
    KOB.hideError("welcome-problem");
    KOB.showScreen("register");
    document.getElementById("register-name").focus();
  });

  document.querySelectorAll(".page-head .back, .alt .link").forEach(function (el) {
    el.addEventListener("click", function (e) {
      e.preventDefault();
      KOB.hideError("welcome-problem");
      KOB.showScreen("welcome");
    });
  });

  // Sign in: the backend is the only judge of ID + password.
  document.getElementById("form-signin").addEventListener("submit", function (e) {
    e.preventDefault();
    KOB.hideError("signin-error");

    var userId = document.getElementById("signin-id").value.trim().toUpperCase();
    if (userId.length === 0) {
      KOB.showError("signin-error", "Please type your User ID, e.g. U001.");
      document.getElementById("signin-id").focus();
      return;
    }
    var password = document.getElementById("signin-password").value;
    if (password.length === 0) {
      KOB.showError("signin-error", "Please type your password.");
      document.getElementById("signin-password").focus();
      return;
    }

    var button = this.querySelector("button[type=submit]");
    button.disabled = true;
    KOB.session.login(userId, password).then(function (failure) {
      button.disabled = false;
      if (failure) {
        KOB.showError("signin-error", KOB.errorMessage(failure));
        return;
      }
      KOB.store.save(KOB.session.token, KOB.session.profile());
      document.getElementById("signin-password").value = "";
      KOB.openMain();
    });
  });

  // Register: Java issues the ID and keeps the role rules; the app signs
  // the new user in straight away. The ID is shown once, prominently —
  // with the password, it is the key to the account.
  document.getElementById("form-register").addEventListener("submit", function (e) {
    e.preventDefault();
    KOB.hideError("register-error");
    var success = document.getElementById("register-success");
    success.hidden = true;

    var name = document.getElementById("register-name").value.trim();
    if (name.length === 0) {
      KOB.showError("register-error", "Please type your name before registering.");
      document.getElementById("register-name").focus();
      return;
    }

    var password = document.getElementById("register-password").value;
    if (password.length < 6) {
      KOB.showError("register-error", "Password must be at least 6 characters.");
      document.getElementById("register-password").focus();
      return;
    }

    var role = document.getElementById("register-role").value;
    var button = this.querySelector("button[type=submit]");
    button.disabled = true;

    KOB.api.register(name, role, password)
      .then(function (reply) {
        if (!KOB.isOk(reply)) {
          button.disabled = false;
          KOB.showError("register-error", KOB.errorMessage(reply));
          return;
        }
        var newUserId = KOB.fields(reply)[1];
        document.getElementById("register-newid").textContent = newUserId;
        success.hidden = false;

        // Auto-login so the user lands straight in the app.
        return KOB.session.login(newUserId, password);
      })
      .then(function (failure) {
        button.disabled = false;
        if (failure) {
          KOB.showError("register-error", KOB.errorMessage(failure));
          return;
        }
        KOB.store.save(KOB.session.token, KOB.session.profile());
        document.getElementById("register-password").value = "";
        KOB.openMain();
      });
  });
};

KOB.bindMain = function () {
  KOB.bindAccountMenu();

  document.getElementById("btn-logout").addEventListener("click", function () {
    KOB.closeAccountMenu();
    // Revoke the session server-side, then forget everything locally.
    // A failure (backend down) still logs the user out of this tab.
    KOB.api.logout(KOB.session.token);
    if (KOB.pwa) { KOB.pwa.clearData(); }
    KOB.store.clear();
    KOB.session.logout();
    location.hash = "";
    KOB.showScreen("welcome");
  });

  // The hash stays on the current tab while the sign-in screen is up:
  // the session is still logged in, so a hash change would route back
  // into the app. "Log out" (which clears the session) owns the hash.
  document.getElementById("btn-switch").addEventListener("click", function () {
    KOB.closeAccountMenu();
    KOB.showScreen("signin");
    document.getElementById("signin-id").focus();
  });

  document.querySelectorAll(".nav-item").forEach(function (item) {
    item.addEventListener("click", function () {
      KOB.showTab(item.getAttribute("data-tab"));
    });
  });
  document.getElementById("btn-myprofile").addEventListener("click", function () {
    KOB.closeAccountMenu();
  });

  // A new language: re-render everything built from pieces (role names,
  // counts, dates) by showing the current tab again.
  KOB.i18n.onChange(function () {
    if (!KOB.session.isLoggedIn()) { return; }
    KOB.renderUser();
    if (KOB.currentTab) { KOB.showTab(KOB.currentTab); }
  });

  // Clicking a nav anchor changes the hash, which hashchange would route;
  // showTab already handled it, so this keeps the two from racing.
  window.addEventListener("hashchange", function () {
    if (KOB.session.isLoggedIn()) { KOB.route(); }
  });
};

// ---------- startup ----------
// Remembered token? Splash, restore the profile from the cache, probe the
// token against Java (any state-changing endpoint works; pendingCount is
// public, so the probe uses the lightest authenticated call there is —
// joinEvent on a bogus event, whose answer is the same Unauthorized line
// when the token is dead and a harmless "not found" style error when it
// is alive). Nothing remembered (or a dead token)? Welcome screen.

KOB.start = function () {
  KOB.bindAuth();
  KOB.bindMain();
  KOB.api.onSessionExpired(KOB.sessionExpired);

  var saved = KOB.store.load();
  if (saved === null) {
    KOB.showScreen("welcome");
    return;
  }

  document.getElementById("splash-sub").textContent =
    "Welcome back — keeping Bali clean";
  KOB.showScreen("splash");

  KOB.restoreSession(saved);
  KOB.renderUser();

  // The probe: a token-authenticated call that changes nothing. A live
  // token gets "ERROR|NotFound|..." (or similar) — anything but the
  // session-expired line means still logged in.
  KOB.api.joinEvent(saved.token, "PROBE").then(function (reply) {
    if (String(reply) === "ERROR|UnauthorizedAccessException|Session expired or not logged in - please login again"
        || !KOB.session.isLoggedIn()) {
      KOB.store.clear();
      KOB.session.logout();
      KOB.showScreen("welcome");
      KOB.showError("welcome-problem",
        "Your session expired — please sign in again.");
      return;
    }
    // Alive: route into the app from the cached profile. The Me and Eco
    // tabs re-read the profile via refresh() on open, so any drift is
    // corrected there; the token itself stays authoritative for actions.
    KOB.route();
  });
};

document.addEventListener("DOMContentLoaded", KOB.start);
