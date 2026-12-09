// ==================== profile.js ====================
// The avatar menu (user ID, role, switch account, log out), opened from the
// avatar at the top-left, and the profile picture upload on the Profile tab.
//
// Every time the menu opens, the identity is re-read from /api/me so
// the name and role shown can never drift stale. Switch account and Log
// out are bound in app.js's bindMain.

"use strict";

KOB.profileView = (function () {

  var el = {};

  function check() {
    el.status.hidden = true;
    return KOB.session.refresh().then(function (failure) {
      if (failure) {
        // Backend down or the ID vanished - Java's own words.
        el.status.textContent = KOB.errorMessage(failure);
        el.status.hidden = false;
        return;
      }
      if (!failure) { KOB.renderUser(); }
    });
  }

  // ---------- profile picture ----------
  // The picture is stored by Java like any photo (POST /api/photo), then
  // attached to the account with /api/setAvatar, so it shows on every
  // device and on the leaderboard.

  function avatarStatus(text, isError) {
    el.avatarStatus.textContent = text;
    el.avatarStatus.classList.toggle("is-error", !!isError);
    el.avatarStatus.hidden = text === "";
  }

  function afterAvatar(name) {
    KOB.session.avatar = name;
    KOB.store.save(KOB.session.token, KOB.session.profile());
    KOB.renderUser();
    var portrait = document.getElementById("profile-avatar");
    portrait.classList.remove("is-new");
    void portrait.offsetWidth;
    portrait.classList.add("is-new");
  }

  function pickAvatar(file) {
    avatarStatus("");
    var name = (file.name || "").toLowerCase();
    var okType = file.type === "image/jpeg" || file.type === "image/png"
      || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png");
    if (!okType) {
      avatarStatus(KOB.t("Only .jpg and .png photos can be used."), true);
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      avatarStatus(KOB.t("That photo is larger than 5 MB — please pick a smaller one."), true);
      return;
    }
    var reader = new FileReader();
    reader.onload = function () {
      var bytes = new Uint8Array(reader.result);
      avatarStatus(KOB.t("Uploading your photo…"));
      el.portraitWrap.classList.add("is-busy");
      KOB.api.uploadPhoto(KOB.session.token, bytes).then(function (reply) {
        if (!KOB.isOk(reply)) { return reply; }
        var stored = KOB.fields(reply)[1] || "";
        return KOB.api.setAvatar(KOB.session.token, stored).then(function (setReply) {
          if (KOB.isOk(setReply)) { afterAvatar(stored); }
          return setReply;
        });
      }).then(function (reply) {
        el.portraitWrap.classList.remove("is-busy");
        if (KOB.isOk(reply)) {
          avatarStatus(KOB.t("Profile picture updated."));
        } else {
          avatarStatus(KOB.errorMessage(reply), true);
        }
      });
    };
    reader.onerror = function () {
      avatarStatus(KOB.t("That file could not be read — try picking it again."), true);
    };
    reader.readAsArrayBuffer(file);
  }

  function removeAvatar() {
    avatarStatus("");
    KOB.api.setAvatar(KOB.session.token, "").then(function (reply) {
      if (KOB.isOk(reply)) {
        afterAvatar("");
        avatarStatus(KOB.t("Profile picture removed."));
      } else {
        avatarStatus(KOB.errorMessage(reply), true);
      }
    });
  }

  function collect() {
    el = {
      status: document.getElementById("me-status"),
      button: document.getElementById("account-btn"),
      avatarFile: document.getElementById("avatar-file"),
      avatarRemove: document.getElementById("avatar-remove"),
      avatarStatus: document.getElementById("avatar-status"),
      portraitWrap: document.querySelector(".portrait-wrap")
    };
    el.button.addEventListener("click", function () {
      if (el.button.getAttribute("aria-expanded") === "true") { check(); }
    });
    el.avatarFile.addEventListener("change", function () {
      if (this.files && this.files[0]) { pickAvatar(this.files[0]); }
      this.value = "";
    });
    el.avatarRemove.addEventListener("click", removeAvatar);
  }

  document.addEventListener("DOMContentLoaded", collect);

  return { check: check };
})();
