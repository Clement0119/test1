// ==================== ui.js ====================
// Small, app-wide interaction polish with no business meaning:
//   * a ripple from the press point on every button, tab and button-like
//     link, so each click visibly answers;
//   * avatar markup shared by the header, the profile and the leaderboard
//     (the uploaded photo when there is one, else the pixel figure).

"use strict";

var KOB = KOB || {};

KOB.ui = (function () {

  var SELECTOR = "button, .btn, .nav-item, .brand, .regency-item, .map-banner";
  var reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function ripple(e) {
    if (reduceMotion || e.button > 0) { return; }
    var host = e.target.closest ? e.target.closest(SELECTOR) : null;
    if (!host || host.disabled || host.classList.contains("regency-pin")
        || host.classList.contains("spot-pin")) { return; }
    var rect = host.getBoundingClientRect();
    var size = Math.max(rect.width, rect.height) * 2;
    var dot = document.createElement("span");
    dot.className = "ripple";
    dot.setAttribute("aria-hidden", "true");
    dot.style.width = dot.style.height = size + "px";
    dot.style.left = (e.clientX - rect.left - size / 2) + "px";
    dot.style.top = (e.clientY - rect.top - size / 2) + "px";
    var style = window.getComputedStyle(host);
    if (style.position === "static") { host.style.position = "relative"; }
    host.classList.add("ripple-host");
    host.appendChild(dot);
    setTimeout(function () {
      if (dot.parentNode) { dot.parentNode.removeChild(dot); }
    }, 600);
  }

  document.addEventListener("pointerdown", ripple, true);

  // The avatar: <img> of the uploaded photo, falling back to the pixel
  // figure if the photo cannot be loaded.
  function avatar(role, userId, photo) {
    var figure = KOB.pixel ? KOB.pixel.avatar(role, userId) : "";
    if (!photo) { return figure; }
    return '<img src="' + KOB.api.photoUrl(photo) + '" alt="" loading="lazy" decoding="async"'
      + ' onerror="this.outerHTML=this.getAttribute(\'data-fallback\')"'
      + ' data-fallback="' + figure.replace(/"/g, "&quot;") + '">';
  }

  return { avatar: avatar };
})();
