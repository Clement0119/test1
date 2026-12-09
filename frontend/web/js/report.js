// ==================== report.js ====================
// Photo upload, AI verification + AI description, and the dirty-spot report.
//
// The person has already chosen WHERE on the map (draft pin), so the area
// is known and shown, never typed. The pipeline:
//
//   pick photo -> POST /api/photo -> GET /api/verifyPhoto   (rubbish or not)
//                                 -> GET /api/describePhoto (what you saw)
//   "Send report" -> GET /api/reportDirty with the stored photo name.
//
// verifyPhoto and describePhoto run side by side as soon as the photo is
// picked, so the person waits once. The AI's description fills the "What
// you saw" box and stays editable.
//
// Thin client rules hold throughout:
//   * No local judgement of the picture. The verdict's word, colour and
//     whether the backend accepts the report all come from Java's reply.
//   * A "clean" verdict does not disable anything here — the person can
//     pick another photo. If they send anyway, /api/reportDirty refuses
//     with UnverifiedEvidenceException and that message is shown verbatim.
//   * FALLBACK| means the AI is offline: the report is still allowed and
//     the person is told so (and types the description themselves).
//   * One pipeline at a time: the button is disabled and the status line
//     says what is happening, so a second click cannot double-submit.

"use strict";

KOB.reportView = (function () {

  // The draft pin + location this report is for (set by map.js).
  var where = { lat: 0, lng: 0, valid: false, area: "" };

  var bytes = null;        // the picked file, as raw bytes
  var previewUrl = "";     // object URL behind the <img> preview (revoked)
  var photoName = "";      // the stored name Java returned for those bytes
  var busy = false;        // one pipeline at a time
  var run = 0;             // bumps per photo, so a stale answer is ignored
  var aiText = "";         // the last description the AI wrote

  var el = {};

  // ---------- small helpers ----------

  function clearError() {
    el.error.textContent = "";
    el.error.hidden = true;
  }

  function showError(message) {
    el.error.textContent = message;
    el.error.hidden = false;
  }

  function setStatus(text) {
    el.status.textContent = text;
    el.status.hidden = text === "";
  }

  function setBusy(on, label) {
    busy = on;
    el.send.disabled = on;
    el.send.classList.toggle("is-busy", on);
    el.send.textContent = KOB.t(label || "Send report");
  }

  // "KUTA" / "nusa dua" -> "Kuta" / "Nusa Dua"
  function titleCase(text) {
    return String(text || "").toLowerCase().replace(/(^|\s)\S/g, function (c) {
      return c.toUpperCase();
    });
  }

  // The verdict card. kind is "rubbish" / "clean" / "unsure" / "offline".
  function showVerdict(kind, word, detail) {
    el.verdict.className = "verdict verdict--" + kind;
    el.verdictWord.textContent = KOB.t(word);
    el.verdictDetail.textContent = detail;
    el.verdict.hidden = false;
  }

  function hideVerdict() {
    el.verdict.hidden = true;
  }

  // The preview is the picked file itself, not the bytes Java stored, so it
  // is fed from an object URL (and released when it is replaced or closed).
  function showPreview(file) {
    clearPreview();
    previewUrl = URL.createObjectURL(file);
    el.preview.src = previewUrl;
    el.preview.hidden = false;
    el.copy.hidden = true;
  }

  function clearPreview() {
    if (previewUrl) { URL.revokeObjectURL(previewUrl); previewUrl = ""; }
    el.preview.hidden = true;
    el.preview.removeAttribute("src");
    el.copy.hidden = false;
  }

  function setWriting(on) {
    el.descWrap.classList.toggle("is-writing", on);
    el.desc.readOnly = on;
  }

  // Java's verdict reply, rendered as one word and one line of context.
  // Nothing is decided here: the branch only chooses how the text looks.
  function readVerdict(reply) {
    if (KOB.isFallback(reply) || !KOB.isOk(reply)) {
      showVerdict("offline", KOB.isFallback(reply) ? "AI check unavailable" : "AI check skipped",
        KOB.t("The report will be sent anyway, for a human check."));
      return;
    }

    var f = KOB.fields(reply);
    var kind = (f[1] || "").trim().toLowerCase();
    var detail = f.length > 2 ? f.slice(2).join("|").trim() : "";

    if (kind === "rubbish") {
      showVerdict("rubbish", "Rubbish seen",
        detail || KOB.t("The AI confirmed litter in this photo."));
    } else if (kind === "clean") {
      showVerdict("clean", "No rubbish seen",
        (detail ? detail + " " : "")
        + KOB.t("The report will be refused — take a photo of the litter itself."));
    } else {
      showVerdict("unsure", "The AI could not tell",
        (detail ? detail + " " : "")
        + KOB.t("The report will be sent for a human check."));
    }
  }

  // The AI's description goes into the box unless the person has already
  // written something of their own there.
  function readDescription(reply) {
    if (KOB.isOk(reply)) {
      var text = KOB.apiMessage(reply).trim();
      var current = el.desc.value.trim();
      if (text !== "" && (current === "" || current === aiText)) {
        el.desc.value = text.slice(0, 200);
        aiText = el.desc.value;
        el.aiTag.hidden = false;
        el.descWrap.classList.remove("is-filled");
        void el.descWrap.offsetWidth;   // restart the highlight animation
        el.descWrap.classList.add("is-filled");
      }
      return true;
    }
    return false;
  }

  // ---------- pick the photo: everything starts here ----------

  // Reading the file's bytes is the browser's job; judging the picture is
  // Java's. A file Java would refuse is caught before it is sent.
  function pick(file) {
    if (busy) { el.file.value = ""; return; }

    clearError();
    hideVerdict();
    bytes = null;
    photoName = "";

    var name = (file.name || "").toLowerCase();
    var wrongType = file.type !== "image/jpeg" && file.type !== "image/png"
      && !name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".png");
    if (wrongType) {
      clearPreview();
      el.photoName.hidden = true;
      showError(KOB.t("Only .jpg and .png photos can be sent (Java checks the file, not the name, so anything else is refused)."));
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      clearPreview();
      el.photoName.hidden = true;
      showError(KOB.t("That photo is larger than 5 MB — please take or pick a smaller one."));
      return;
    }

    var reader = new FileReader();
    reader.onload = function () {
      bytes = new Uint8Array(reader.result);
      showPreview(file);
      el.photoName.textContent = file.name;
      el.photoName.hidden = false;
      analyse();
    };
    reader.onerror = function () {
      bytes = null;
      clearPreview();
      el.photoName.hidden = true;
      showError(KOB.t("That file could not be read — try picking it again."));
    };
    reader.readAsArrayBuffer(file);
  }

  // Upload once, then ask for the verdict and the description together.
  function analyse() {
    var mine = ++run;
    clearError();
    hideVerdict();
    setBusy(true, "Checking the photo…");
    setWriting(true);
    setStatus(KOB.t("The AI is checking the photo and writing a description — this can take up to half a minute."));

    KOB.api.uploadPhoto(KOB.session.token, bytes).then(function (uploadReply) {
      if (mine !== run) { return; }
      if (!KOB.isOk(uploadReply)) {
        setBusy(false);
        setWriting(false);
        setStatus("");
        showError(KOB.errorMessage(uploadReply));
        return;
      }
      photoName = KOB.fields(uploadReply)[1] || "";
      var lang = KOB.i18n.lang();
      return Promise.all([
        KOB.api.verifyPhoto(KOB.session.token, photoName),
        KOB.api.describePhoto(KOB.session.token, photoName, lang)
      ]).then(function (replies) {
        if (mine !== run) { return; }
        setBusy(false);
        setWriting(false);
        readVerdict(replies[0]);
        var described = readDescription(replies[1]);
        if (described) {
          setStatus(KOB.t("Check the description, then send the report."));
        } else {
          setStatus(KOB.t("The AI could not describe this photo — please type what you saw."));
          el.desc.focus();
        }
      });
    });
  }

  // ---------- file the report ----------

  function send() {
    if (busy) { return; }
    clearError();
    var desc = el.desc.value.trim();
    if (desc === "") {
      showError(KOB.t("Please add a photo or a short description of what you saw."));
      el.desc.focus();
      return;
    }
    var area = where.area || KOB.t("Bali");

    var point = where.valid ? { lat: where.lat, lng: where.lng } : null;
    setBusy(true, "Sending the report…");
    setStatus(KOB.t("Sending the report to the map…"));

    // photoName is empty when no photo was added: Java accepts a report
    // without evidence.
    KOB.api.reportDirty(KOB.session.token, area, desc, photoName, point)
      .then(function (reportReply) {
        setBusy(false);
        if (!KOB.isOk(reportReply)) {
          // The backend owns the rule (a clean verdict is refused here, not
          // in this file); its message is shown word for word.
          showError(KOB.errorMessage(reportReply));
          setStatus("");
          return;
        }

        var spotId = KOB.fields(reportReply)[1] || "";
        close();
        // map.js refreshes now (not at the next 5 s poll), centres on the
        // new pin and opens its sheet, so the person sees what everyone
        // else will see.
        if (KOB.pages.map && KOB.pages.map.afterReport) {
          KOB.pages.map.afterReport(spotId, point);
        }
      });
  }

  // ---------- open / close ----------

  function open(point, suggestedArea) {
    where = point && isFinite(point.lat) && isFinite(point.lng)
      ? { lat: point.lat, lng: point.lng, valid: true, area: titleCase(suggestedArea) }
      : { lat: 0, lng: 0, valid: false, area: titleCase(suggestedArea) };

    el.area.textContent = where.area || KOB.t("Bali");
    el.where.textContent = where.valid
      ? where.lat.toFixed(5) + ", " + where.lng.toFixed(5) + " · " + KOB.t("draft pin")
      : KOB.t("No pin yet — tap the map first.");

    // A brand-new form every time; a half-finished report never leaks into
    // the next one.
    run++;
    bytes = null;
    photoName = "";
    aiText = "";
    el.file.value = "";
    clearPreview();
    el.photoName.hidden = true;
    el.desc.value = "";
    el.aiTag.hidden = true;
    el.descWrap.classList.remove("is-filled");
    setWriting(false);
    hideVerdict();
    clearError();
    setStatus("");
    setBusy(false);

    if (KOB.aiView && KOB.aiView.close) { KOB.aiView.close(); }
    el.sheet.hidden = false;
  }

  function close() {
    run++;
    busy = false;
    el.sheet.hidden = true;
  }

  // ---------- setup ----------

  function collect() {
    el = {
      sheet: document.getElementById("report-sheet"),
      where: document.getElementById("report-where"),
      area: document.getElementById("report-area"),
      file: document.getElementById("report-file"),
      preview: document.getElementById("photo-preview"),
      copy: document.getElementById("photo-copy"),
      photoName: document.getElementById("photo-name"),
      desc: document.getElementById("report-desc"),
      descWrap: document.getElementById("desc-wrap"),
      aiTag: document.getElementById("desc-ai-tag"),
      verdict: document.getElementById("report-verdict"),
      verdictWord: document.getElementById("verdict-word"),
      verdictDetail: document.getElementById("verdict-detail"),
      status: document.getElementById("report-status"),
      error: document.getElementById("report-error"),
      send: document.getElementById("report-send")
    };

    el.file.addEventListener("change", function () {
      if (this.files && this.files[0]) { pick(this.files[0]); }
    });

    el.send.addEventListener("click", send);

    // Once the person edits the AI text, it is theirs.
    el.desc.addEventListener("input", function () {
      if (el.desc.value.trim() !== aiText) { el.aiTag.hidden = true; }
    });

    document.getElementById("report-close").addEventListener("click", close);
  }

  document.addEventListener("DOMContentLoaded", collect);

  return {
    open: open,
    close: close
  };
})();
