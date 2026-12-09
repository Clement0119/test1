// ==================== ai.js ====================
// The AI waste sorter: a sheet on the map page (the separate Sort tab was
// folded into the map). One question about a waste item, one answer.
//
// Thin client rules:
//   * The advice text is Java's reply, verbatim — OK|<advice> or
//     FALLBACK|<offline Bali rule>. The client never writes its own
//     sorting advice and never hides the fact that the AI was offline.
//   * /api/askAI can take up to ~38 s, so the wait is said plainly and the
//     button stays disabled until Java answers.
//   * The chosen interface language is passed along (lang=), so the AI
//     answers in it.

"use strict";

KOB.aiView = (function () {

  var busy = false;

  var el = {};

  function showAiError(message) {
    el.aiError.textContent = message;
    el.aiError.hidden = message === "";
  }

  // ---------- asking ----------

  function ask() {
    if (busy) { return; }
    var item = el.item.value.trim();
    if (item === "") {
      showAiError(KOB.t("Type the item you are holding, e.g. oily banana leaf."));
      el.item.focus();
      return;
    }

    showAiError("");
    el.answer.hidden = true;
    busy = true;
    el.send.disabled = true;
    el.send.classList.add("is-busy");
    el.send.textContent = KOB.t("Asking the AI…");
    el.wait.hidden = false;

    KOB.api.askAI(item, KOB.i18n.lang()).then(function (reply) {
      busy = false;
      el.send.disabled = false;
      el.send.classList.remove("is-busy");
      el.send.textContent = KOB.t("Ask the AI");
      el.wait.hidden = true;

      if (reply.indexOf("ERROR|") === 0) {
        showAiError(KOB.errorMessage(reply));
        return;
      }

      // OK|advice or FALLBACK|offline advice — both are Java's answer and
      // both are shown; the fallback is labelled as the offline rule so
      // nobody mistakes it for a live AI verdict.
      var offline = KOB.isFallback(reply);
      el.answer.classList.toggle("is-fallback", offline);
      el.answerWord.textContent = KOB.t(offline ? "Offline Bali rule" : "Sorting advice");
      el.answerText.textContent = KOB.apiMessage(reply);
      el.answer.hidden = false;
      el.item.value = "";
    });
  }

  // ---------- open / close (the map's "Sort waste" button) ----------

  function open() {
    // Only one sheet at a time on the map.
    ["map-sheet", "report-sheet", "bin-sheet", "clean-sheet"].forEach(function (id) {
      var sheet = document.getElementById(id);
      if (sheet) { sheet.hidden = true; }
    });
    el.sheet.hidden = false;
    el.item.focus();
  }

  function close() {
    el.sheet.hidden = true;
  }

  function collect() {
    el = {
      sheet: document.getElementById("ai-sheet"),
      item: document.getElementById("ai-item"),
      send: document.getElementById("ai-send"),
      wait: document.getElementById("ai-wait"),
      answer: document.getElementById("ai-answer"),
      answerWord: document.getElementById("ai-answer-word"),
      answerText: document.getElementById("ai-answer-text"),
      aiError: document.getElementById("ai-error")
    };

    el.send.addEventListener("click", ask);
    el.item.addEventListener("keydown", function (e) {
      if (e.key === "Enter") { e.preventDefault(); ask(); }
    });
    document.getElementById("ai-close").addEventListener("click", close);
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && !el.sheet.hidden) { close(); }
    });
  }

  document.addEventListener("DOMContentLoaded", collect);

  return { open: open, close: close };
})();
