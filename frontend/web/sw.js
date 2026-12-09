// ==================== sw.js ====================
// Service worker for the installable Subak app (PWA).
//
//   * App shell (HTML, CSS, JS, pictures): network first, so an updated
//     file reaches the page at once; the cached copy is used offline.
//   * Read-only API answers (events, leaderboard, spots, tiers, profile,
//     favorites, photos): network first; offline, the last answer is
//     served with the header X-KOB-Offline: 1 so the page can say so.
//   * Every other /api/ call (join, log trash, report...) goes straight
//     to Java: actions need a connection and are never faked offline.
//   * Map tiles and the font are kept as they are seen (cache first).
// No business logic lives here: it only stores what Java already sent.

"use strict";

var VERSION = "subak-v3";
var SHELL = "shell-" + VERSION;
var DATA = "data-" + VERSION;
var TILES = "tiles-" + VERSION;
var MAX_TILES = 400;

var SHELL_FILES = [
    "/",
    "/index.html",
    "/manifest.webmanifest",
    "/css/app.css", "/css/map.css", "/css/events.css", "/css/eco.css",
    "/js/api.js", "/js/i18n-strings.js", "/js/i18n.js", "/js/ui.js", "/js/pixel.js",
    "/js/app.js", "/js/map.js", "/js/report.js", "/js/gov.js", "/js/events.js",
    "/js/eco.js", "/js/ai.js", "/js/profile.js", "/js/pwa.js",
    "/assets/leaflet/leaflet.css", "/assets/leaflet/leaflet.js",
    "/assets/hero.jpg", "/assets/profile-terraces.svg",
    "/assets/icons/icon-192.png", "/assets/icons/icon-512.png",
    "/assets/badges/tier-1.svg",
    "/assets/badges/tier-2.svg",
    "/assets/badges/tier-3.svg",
    "/assets/badges/tier-4.svg",
    "/assets/badges/tier-5.svg",
    "/assets/pixel/arrow-left.png",
    "/assets/pixel/arrow-right.png",
    "/assets/pixel/badge-chevron.png",
    "/assets/pixel/badge-recycle.png",
    "/assets/pixel/badge-ten.png",
    "/assets/pixel/bin-open.png",
    "/assets/pixel/close-icon.png",
    "/assets/pixel/left-border.png",
    "/assets/pixel/left-border2.png",
    "/assets/pixel/level-border.png",
    "/assets/pixel/logo-clear.png",
    "/assets/pixel/logo.ico",
    "/assets/pixel/logo.png",
    "/assets/pixel/map-badung.png",
    "/assets/pixel/map-bali.png",
    "/assets/pixel/map-bangli.png",
    "/assets/pixel/map-buleleng.png",
    "/assets/pixel/map-denpasar.png",
    "/assets/pixel/map-gianyar.png",
    "/assets/pixel/map-jembrana.png",
    "/assets/pixel/map-karangasem.png",
    "/assets/pixel/map-klungkung.png",
    "/assets/pixel/map-tabanan.png",
    "/assets/pixel/maximize-icon.png",
    "/assets/pixel/middle-border.png",
    "/assets/pixel/middle-border2.png",
    "/assets/pixel/minimize-icon.png",
    "/assets/pixel/naga-graphic.png",
    "/assets/pixel/right-border.png",
    "/assets/pixel/right-border2.png",
    "/assets/pixel/scroll-graphic.png",
    "/assets/pixel/ship-graphic.png",
    "/assets/pixel/trash-open.png",
    "/assets/pixel/wave-graphic.png",
];

// API paths whose last answer may be shown offline (read-only ones).
var READ_API = ["/api/events", "/api/leaderboard", "/api/spots", "/api/tiers",
    "/api/me", "/api/favorites", "/api/pendingCount", "/api/photo"];

self.addEventListener("install", function (event) {
    event.waitUntil(
        caches.open(SHELL).then(function (cache) {
            // One missing file must not stop the install: add them one by one.
            return Promise.all(SHELL_FILES.map(function (url) {
                return cache.add(new Request(url, { cache: "reload" })).catch(function () { });
            }));
        }).then(function () { return self.skipWaiting(); })
    );
});

self.addEventListener("activate", function (event) {
    event.waitUntil(
        caches.keys().then(function (keys) {
            return Promise.all(keys.filter(function (key) {
                return key.indexOf(VERSION) === -1;
            }).map(function (key) { return caches.delete(key); }));
        }).then(function () { return self.clients.claim(); })
    );
});

function networkFirst(request, cacheName, markOffline) {
    return fetch(request).then(function (response) {
        if (response && response.ok) {
            var copy = response.clone();
            caches.open(cacheName).then(function (cache) { cache.put(request, copy); });
        }
        return response;
    }).catch(function () {
        return caches.match(request).then(function (cached) {
            if (!cached) { throw new Error("offline and not cached"); }
            if (!markOffline) { return cached; }
            return cached.blob().then(function (body) {
                var headers = new Headers(cached.headers);
                headers.set("X-KOB-Offline", "1");
                return new Response(body, { status: 200, headers: headers });
            });
        });
    });
}

function cacheFirst(request, cacheName, limit) {
    return caches.match(request).then(function (cached) {
        if (cached) { return cached; }
        return fetch(request).then(function (response) {
            if (response && (response.ok || response.type === "opaque")) {
                var copy = response.clone();
                caches.open(cacheName).then(function (cache) {
                    cache.put(request, copy);
                    if (limit) {
                        cache.keys().then(function (keys) {
                            if (keys.length > limit) { cache.delete(keys[0]); }
                        });
                    }
                });
            }
            return response;
        });
    });
}

self.addEventListener("fetch", function (event) {
    var request = event.request;
    if (request.method !== "GET") { return; }
    var url = new URL(request.url);

    if (url.origin === self.location.origin) {
        if (url.pathname.indexOf("/api/") === 0) {
            if (READ_API.indexOf(url.pathname) !== -1) {
                event.respondWith(networkFirst(request, DATA, true));
            }
            return;   // actions: straight to Java
        }
        // Page navigations fall back to the cached app shell.
        if (request.mode === "navigate") {
            event.respondWith(networkFirst(request, SHELL, false).catch(function () {
                return caches.match("/index.html");
            }));
            return;
        }
        event.respondWith(networkFirst(request, SHELL, false));
        return;
    }
    if (url.hostname === "tile.openstreetmap.org") {
        event.respondWith(cacheFirst(request, TILES, MAX_TILES));
        return;
    }
    if (url.hostname === "fonts.googleapis.com" || url.hostname === "fonts.gstatic.com") {
        event.respondWith(cacheFirst(request, SHELL, 0));
    }
});
