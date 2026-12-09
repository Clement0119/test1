// ==================== i18n.js ====================
// Interface languages for the Subak web app: English, Bahasa Melayu,
// 中文 (Simplified Chinese) and தமிழ் (Tamil) — the languages Malaysian
// apps usually offer.
//
// How it works:
//   * The English sentence IS the key. KOB.I18N_STRINGS (i18n-strings.js)
//     maps each English string to its ms / zh / ta translation.
//   * Static text and the text the page scripts set (textContent,
//     placeholder, aria-label, title, alt) is translated automatically: a
//     MutationObserver looks at every text node / attribute that appears,
//     and if its whole text is a known English string (or a translation of
//     one) it is swapped for the chosen language. Scripts therefore keep
//     plain English literals.
//   * Sentences built from pieces ("3 spots · updated 10:41") use
//     KOB.t("{n} spots", { n: 3 }) so the pattern is translated as a whole.
//   * Anything inside translate="no" (names, user-written text, the
//     language list itself) is never touched.
//   * Java's own messages (ERROR|...) stay in English; the AI answers in the
//     chosen language because the code is sent as lang=.
//
// The choice is remembered on this device (localStorage "kob.lang").

"use strict";

var KOB = KOB || {};

KOB.i18n = (function () {

  var LANGS = ["en", "ms", "zh", "ta"];
  var LOCALES = { en: "en-MY", ms: "ms-MY", zh: "zh-CN", ta: "ta-MY" };
  var HTML_LANG = { en: "en", ms: "ms", zh: "zh-Hans", ta: "ta" };
  var STORE_KEY = "kob.lang";

  var table = KOB.I18N_STRINGS || {};
  var current = "en";
  var listeners = [];

  // Any known text (English or any translation) -> its English key.
  var reverse = {};
  Object.keys(table).forEach(function (key) {
    reverse[key] = key;
  });
  Object.keys(table).forEach(function (key) {
    var row = table[key];
    LANGS.forEach(function (lang) {
      if (lang !== "en" && row[lang] && !reverse.hasOwnProperty(row[lang])) {
        reverse[row[lang]] = key;
      }
    });
  });

  // What each node / attribute was translated from, so a later language
  // switch starts from the right English key even when two keys share a
  // translation.
  var nodeKeys = new WeakMap();
  var attrKeys = new WeakMap();
  var ATTRS = ["placeholder", "aria-label", "title", "alt"];

  function word(key, lang) {
    var row = table[key];
    if (lang === "en" || !row || !row[lang]) { return key; }
    return row[lang];
  }

  // KOB.t("Send report") or KOB.t("{n} joined", { n: 4 })
  function t(key, vars) {
    var out = word(key, current);
    if (vars) {
      Object.keys(vars).forEach(function (name) {
        out = out.split("{" + name + "}").join(String(vars[name]));
      });
    }
    return out;
  }

  function skip(element) {
    if (!element || !element.closest) { return false; }
    return element.closest('[translate="no"], script, style, .leaflet-tile-container') !== null;
  }

  function keyFor(text, remembered) {
    if (remembered && (word(remembered, current) === text || remembered === text
        || LANGS.some(function (l) { return word(remembered, l) === text; }))) {
      return remembered;
    }
    return reverse.hasOwnProperty(text) ? reverse[text] : null;
  }

  function translateTextNode(node) {
    var raw = node.nodeValue;
    if (!raw) { return; }
    // Markup wraps long sentences over several lines: compare with the
    // whitespace collapsed, keep the node's leading/trailing spaces.
    var text = raw.trim().replace(/\s+/g, " ");
    if (text === "" || skip(node.parentElement)) { return; }
    var key = keyFor(text, nodeKeys.get(node));
    if (!key) { return; }
    nodeKeys.set(node, key);
    var out = word(key, current);
    if (out !== text) {
      var lead = raw.match(/^\s*/)[0];
      var tail = raw.match(/\s*$/)[0];
      node.nodeValue = lead + out + tail;
    }
  }

  function translateAttrs(element) {
    if (skip(element)) { return; }
    var memo = attrKeys.get(element) || {};
    ATTRS.forEach(function (name) {
      if (!element.hasAttribute(name)) { return; }
      var text = element.getAttribute(name).trim();
      if (text === "") { return; }
      var key = keyFor(text, memo[name]);
      if (!key) { return; }
      memo[name] = key;
      var out = word(key, current);
      if (out !== text) { element.setAttribute(name, out); }
    });
    attrKeys.set(element, memo);
  }

  function translateTree(root) {
    if (!root) { return; }
    if (root.nodeType === 3) { translateTextNode(root); return; }
    if (root.nodeType !== 1) { return; }
    translateAttrs(root);
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
    var node = walker.nextNode();
    while (node) {
      if (node.nodeType === 3) { translateTextNode(node); } else { translateAttrs(node); }
      node = walker.nextNode();
    }
  }

  // Watch everything the scripts write. Our own writes produce mutations
  // too, but translating an already-translated text is a no-op, so the
  // loop settles immediately.
  function observe() {
    var observer = new MutationObserver(function (records) {
      records.forEach(function (r) {
        if (r.type === "characterData") {
          translateTextNode(r.target);
        } else if (r.type === "attributes") {
          translateAttrs(r.target);
        } else {
          r.addedNodes.forEach(translateTree);
        }
      });
    });
    observer.observe(document.body, {
      subtree: true, childList: true, characterData: true,
      attributes: true, attributeFilter: ATTRS
    });
  }

  function lang() { return current; }

  function locale() { return LOCALES[current] || "en-MY"; }

  function set(next, quiet) {
    if (LANGS.indexOf(next) === -1) { next = "en"; }
    current = next;
    try { localStorage.setItem(STORE_KEY, next); } catch (e) { /* private mode */ }
    document.documentElement.lang = HTML_LANG[next];
    document.documentElement.setAttribute("data-lang", next);
    var select = document.getElementById("lang-select");
    if (select && select.value !== next) { select.value = next; }
    translateTree(document.body);
    if (document.title) {
      var parts = document.title.split(" — ");
      var key = reverse[parts[0]];
      if (key) { parts[0] = word(key, next); document.title = parts.join(" — "); }
    }
    if (!quiet) { listeners.forEach(function (fn) { fn(next); }); }
  }

  // Pages re-render their built sentences (counts, dates) when told.
  function onChange(fn) {
    if (typeof fn === "function") { listeners.push(fn); }
  }

  function start() {
    var saved = "en";
    try { saved = localStorage.getItem(STORE_KEY) || "en"; } catch (e) { saved = "en"; }
    set(saved, true);
    observe();
    var select = document.getElementById("lang-select");
    if (select) {
      select.value = current;
      select.addEventListener("change", function () { set(select.value); });
    }
  }

  // Runs before the page scripts' own DOMContentLoaded handlers (this file
  // is loaded first), so the first paint is already in the chosen language.
  document.addEventListener("DOMContentLoaded", start);

  return {
    t: t,
    lang: lang,
    locale: locale,
    set: set,
    onChange: onChange,
    translate: translateTree,
    LANGS: LANGS
  };
})();

KOB.t = KOB.i18n.t;
