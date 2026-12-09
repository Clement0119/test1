// ==================== pwa.js ====================
// Makes Subak installable and usable offline:
//   * registers sw.js (browsers only allow it on https:// or localhost);
//   * shows "Install the app" in the avatar menu when the browser offers
//     installation (Chrome / Edge / Android), and the Add-to-Home-Screen
//     hint on iPhone, where Safari has no install prompt;
//   * shows the offline note while pages are drawn from the saved copy
//     (api.js raises "kob:offline" / "kob:online").

"use strict";

KOB.pwa = (function () {

  var deferred = null;   // the browser's install prompt, kept for the button

  function standalone() {
    return window.matchMedia("(display-mode: standalone)").matches
      || window.navigator.standalone === true;
  }

  function isIOS() {
    return /iphone|ipad|ipod/i.test(navigator.userAgent)
      || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  }

  function register() {
    if (!("serviceWorker" in navigator) || !window.isSecureContext) { return; }
    navigator.serviceWorker.register("sw.js").catch(function () {
      // Not fatal: the app still works online without it.
    });
  }

  function setOffline(on) {
    var note = document.getElementById("offline-note");
    if (note) { note.hidden = !on; }
  }

  function bind() {
    var button = document.getElementById("btn-install");
    var hint = document.getElementById("install-hint");
    if (!button) { return; }

    window.addEventListener("beforeinstallprompt", function (e) {
      e.preventDefault();
      deferred = e;
      button.hidden = standalone();
    });
    window.addEventListener("appinstalled", function () {
      deferred = null;
      button.hidden = true;
    });
    button.addEventListener("click", function () {
      if (!deferred) { return; }
      deferred.prompt();
      deferred.userChoice.then(function () {
        deferred = null;
        button.hidden = true;
      });
    });
    hint.hidden = !(isIOS() && !standalone());

    window.addEventListener("kob:offline", function () { setOffline(true); });
    window.addEventListener("kob:online", function () { setOffline(false); });
    window.addEventListener("online", function () { setOffline(false); });
  }

  // Log out: forget the saved API answers (they belong to this account).
  function clearData() {
    if (!("caches" in window)) { return; }
    caches.keys().then(function (keys) {
      keys.forEach(function (key) {
        if (key.indexOf("data-") === 0) { caches.delete(key); }
      });
    });
  }

  register();
  document.addEventListener("DOMContentLoaded", bind);

  return { isStandalone: standalone, clearData: clearData };
})();
