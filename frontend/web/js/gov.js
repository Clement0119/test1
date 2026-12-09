// ==================== gov.js ====================
// Phase 6: the government employee's two map tools.
//
//   Add a bin     GET /api/addBin    with the tapped coordinates
//   Mark cleaned  POST /api/photo -> GET /api/cleanSpot, with photo proof
//
// Thin client rules hold throughout:
//   * Who sees the tools is presentation only — Java's UnauthorizedAccessException
//     is always possible and always shown verbatim.
//   * "Mark cleaned" requires a photo because Java's verifyDirtySpot throws
//     MissingEvidenceException without one; the UI asks for it, Java enforces it.
//   * No weight, capacity or permission is ever computed here.

"use strict";

KOB.govView = (function () {

  // The bin form's target (set by map.js from the sheet's spot).
  var binAt = null;

  var cleanBytes = null;     // the proof photo's raw bytes
  var cleanName = "";        // the stored name Java returned
  var previewUrl = "";
  var cleanSpotId = "";
  var cleanArea = "";
  var busy = false;

  var el = {};

  // ---------- small helpers ----------
  // Each sheet has its own error line, so a refusal never appears on the
  // other form.

  function clearError() {
    el.binError.textContent = "";
    el.binError.hidden = true;
    el.cleanError.textContent = "";
    el.cleanError.hidden = true;
  }

  function showError(message, sheet) {
    var target = sheet === "clean" ? el.cleanError : el.binError;
    target.textContent = message;
    target.hidden = false;
  }

  function setStatus(text) {
    el.status.textContent = text;
    el.status.hidden = text === "";
  }

  // ---------- add a bin ----------

  function submitBin() {
    if (busy) { return; }
    var area = el.binArea.value.trim();
    var desc = el.binDesc.value.trim();
    if (area === "" || desc === "") {
      showError("Area and a short description are both required.", "bin");
      return;
    }
    var point = binAt && binAt.valid ? { lat: binAt.lat, lng: binAt.lng } : null;
    el.binSend.disabled = true;
    el.binSend.textContent = "Adding bin…";

    KOB.api.addBin(KOB.session.token, area, desc, el.binBins.value.trim(), point)
      .then(function (reply) {
        el.binSend.disabled = false;
        el.binSend.textContent = "Add bin";
        if (!KOB.isOk(reply)) {
          showError(KOB.errorMessage(reply), "bin");
          return;
        }
        closeBin();
        if (KOB.pages.map && KOB.pages.map.afterAdd) {
          KOB.pages.map.afterAdd(KOB.fields(reply)[1] || "", point);
        }
      });
  }

  // ---------- mark cleaned ----------

  function pickProof(file) {
    if (busy) { el.cleanFile.value = ""; return; }
    clearError();
    cleanBytes = null;
    cleanName = "";

    var name = (file.name || "").toLowerCase();
    var wrongType = file.type !== "image/jpeg" && file.type !== "image/png"
      && !name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".png");
    if (wrongType) {
      clearPreview();
      showError("Only .jpg and .png photos can be sent.", "clean");
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      clearPreview();
      showError("That photo is larger than 5 MB — please pick a smaller one.", "clean");
      return;
    }

    var reader = new FileReader();
    reader.onload = function () {
      cleanBytes = new Uint8Array(reader.result);
      clearPreview();
      previewUrl = URL.createObjectURL(file);
      el.cleanPreview.src = previewUrl;
      el.cleanPreview.hidden = false;
      el.cleanName.textContent = file.name;
      el.cleanName.hidden = false;
      el.cleanSend.textContent = "Upload photo and mark cleaned";
      setStatus("Photo ready.");
    };
    reader.onerror = function () {
      clearPreview();
      showError("That file could not be read — try picking it again.", "clean");
    };
    reader.readAsArrayBuffer(file);
  }

  function clearPreview() {
    if (previewUrl) { URL.revokeObjectURL(previewUrl); previewUrl = ""; }
    el.cleanPreview.hidden = true;
    el.cleanPreview.removeAttribute("src");
    el.cleanName.hidden = true;
  }

  function submitClean() {
    if (busy) { return; }
    if (!cleanBytes) {
      showError("A proof photo is required — Java refuses a cleanup without evidence.", "clean");
      return;
    }
    busy = true;
    el.cleanSend.disabled = true;
    el.cleanSend.textContent = "Uploading photo…";
    setStatus("Uploading the proof photo…");

    KOB.api.uploadPhoto(KOB.session.token, cleanBytes).then(function (uploadReply) {
      if (!KOB.isOk(uploadReply)) {
        busy = false;
        el.cleanSend.disabled = false;
        el.cleanSend.textContent = "Upload photo and mark cleaned";
        setStatus("");
        showError(KOB.errorMessage(uploadReply), "clean");
        return;
      }
      cleanName = KOB.fields(uploadReply)[1] || "";
      el.cleanSend.textContent = "Marking cleaned…";
      setStatus("Marking the spot cleaned…");

      KOB.api.cleanSpot(KOB.session.token, cleanSpotId, cleanName)
        .then(function (reply) {
          busy = false;
          el.cleanSend.disabled = false;
          el.cleanSend.textContent = "Upload photo and mark cleaned";
          if (!KOB.isOk(reply)) {
            setStatus("");
            showError(KOB.errorMessage(reply), "clean");
            return;
          }
          closeClean();
          if (KOB.pages.map && KOB.pages.map.afterAdd) {
            KOB.pages.map.afterAdd(cleanSpotId, null);
          }
          // The reporter's points may have moved (+15 REPORT_VERIFIED);
          // the header is re-read from Java, never counted here.
          if (KOB.session.refresh) { KOB.session.refresh().then(KOB.renderUser); }
        });
    });
  }

  // ---------- open / close ----------

  function openBin(point, suggestedArea) {
    binAt = point && isFinite(point.lat) && isFinite(point.lng)
      ? { lat: point.lat, lng: point.lng, valid: true }
      : { lat: 0, lng: 0, valid: false };

    el.binWhere.textContent = binAt.valid
      ? KOB.t("Pin at {where}", { where: binAt.lat.toFixed(5) + ", " + binAt.lng.toFixed(5) })
      : "No pin — the bin is placed by area name.";
    el.binArea.value = suggestedArea || "";
    el.binDesc.value = "";
    el.binBins.value = "General";
    clearError();
    el.binSend.disabled = false;
    el.binSend.textContent = "Add bin";
    el.binSheet.hidden = false;
  }

  function closeBin() {
    el.binSheet.hidden = true;
  }

  function openClean(spotId, area) {
    cleanSpotId = spotId;
    cleanArea = area;
    el.cleanTitle.textContent = KOB.t("Mark {place} cleaned", { place: area || spotId });
    el.cleanFile.value = "";
    clearPreview();
    cleanBytes = null;
    cleanName = "";
    busy = false;
    clearError();
    setStatus("");
    el.cleanSend.disabled = false;
    el.cleanSend.textContent = "Upload photo and mark cleaned";
    el.cleanSheet.hidden = false;
  }

  function closeClean() {
    el.cleanSheet.hidden = true;
  }

  // ---------- setup ----------

  function collect() {
    el = {
      binSheet: document.getElementById("bin-sheet"),
      binWhere: document.getElementById("bin-where"),
      binArea: document.getElementById("bin-area"),
      binDesc: document.getElementById("bin-desc"),
      binBins: document.getElementById("bin-bins"),
      binSend: document.getElementById("bin-send"),
      cleanSheet: document.getElementById("clean-sheet"),
      cleanTitle: document.getElementById("clean-title"),
      cleanFile: document.getElementById("clean-file"),
      cleanPreview: document.getElementById("clean-preview"),
      cleanName: document.getElementById("clean-photo-name"),
      cleanSend: document.getElementById("clean-send"),
      binError: document.getElementById("gov-error"),
      cleanError: document.getElementById("clean-error"),
      status: document.getElementById("gov-status")
    };

    el.binSend.addEventListener("click", submitBin);
    document.getElementById("bin-close").addEventListener("click", closeBin);

    el.cleanFile.addEventListener("change", function () {
      if (this.files && this.files[0]) { pickProof(this.files[0]); }
    });
    el.cleanSend.addEventListener("click", submitClean);
    document.getElementById("clean-close").addEventListener("click", closeClean);
  }

  document.addEventListener("DOMContentLoaded", collect);

  return {
    openBin: openBin,
    openClean: openClean
  };
})();
