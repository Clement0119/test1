// ==================== events.js ====================
// The Events page: a grid of ticket-style cards (poster or pixel scene,
// date and name). Hovering lifts a ticket and shows its heart (favorites,
// saved by Java); clicking opens a dialog with every detail, the Join
// button and, for the event's organizer, points / complete / poster.
//
// Thin client rules hold throughout:
//   * Seats (12/20) come from /api/events, never counted here.
//   * Join errors (full, duplicate) are Java's and shown verbatim.
//   * The trash logger sends Type + Weight and echoes the points/level/badge
//     Java returns — it never computes 4.5 kg = 45 pts itself.
//   * Create and report are organizer-only *in presentation*; the backend
//     remains the authority (a non-organizer simply never sees the buttons,
//     and Java would refuse them anyway).

"use strict";

KOB.eventsView = (function () {

  var events = [];
  var favorites = [];       // event IDs this volunteer saved (from Java)
  var filter = "all";       // "all" or "saved"
  var pickPoint = null;
  var posterFile = null;    // cover poster chosen in the create form
  var busy = false;

  var el = {};

  // ---------- small helpers ----------

  function showPageError(message) {
    el.pageError.textContent = message;
    el.pageError.hidden = message === "";
  }

  function showFormError(message) {
    el.formError.textContent = message;
    el.formError.hidden = message === "";
  }

  function showLogError(message) {
    el.logError.textContent = message;
    el.logError.hidden = message === "";
  }

  function dateLabel(text) {
    var date = new Date(text + "T00:00:00");
    if (isNaN(date.getTime())) { return text; }
    return new Intl.DateTimeFormat(KOB.i18n.locale(),
      { weekday: "short", day: "numeric", month: "short" }).format(date);
  }

  function number(value) {
    var n = parseFloat(value);
    return isFinite(n) ? n : 0;
  }

  // ---------- loading ----------

  // /api/events lines:
  //   EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|OrganizerID|Status|Poster
  function readEvents(text) {
    var out = [];
    KOB.lines(text).forEach(function (line) {
      var f = line.split("|");
      if (f.length < 9) { return; }
      var cap = parseInt(f[4], 10) || 0;
      var count = parseInt(f[5], 10) || 0;
      var wide = f.length >= 12;
      var people = String(f[6] || "").toUpperCase().split(",");
      out.push({
        id: f[0],
        title: f[1] || "Cleanup event",
        category: f[2] || "",
        date: f[3] || "",
        cap: cap,
        count: count,
        seatsLeft: cap - count,
        lat: number(f[7]),
        lng: number(f[8]),
        points: wide ? parseInt(f[9], 10) || 0 : 0,
        organizer: wide && f[10] !== "NONE" ? f[10] : "",
        completed: wide && f[11] === "COMPLETED",
        poster: f.length >= 13 && f[12] !== "NONE" ? f[12] : "",
        joined: people.indexOf(KOB.session.userId.toUpperCase()) !== -1
      });
    });
    // Soonest first: the next cleanup a person can still join leads the page.
    out.sort(function (a, b) { return a.date < b.date ? -1 : 1; });
    return out;
  }

  // True when the signed-in organizer may manage this event: its own
  // organizer, or any organizer for an older event with none recorded.
  // Presentation only - Java checks the same rule and refuses otherwise.
  function canManage(event) {
    return KOB.session.isOrganizer() &&
      (event.organizer === "" || event.organizer.toUpperCase() === KOB.session.userId.toUpperCase());
  }

  function findEvent(id) {
    for (var i = 0; i < events.length; i++) {
      if (events[i].id === id) { return events[i]; }
    }
    return null;
  }

  // The colour band at the foot of each ticket, by kind of event.
  function tone(category) {
    var tones = { "CLEANUP": "cleanup", "FUN RUN": "run",
      "FUNDRAISING": "fund", "AWARENESS": "aware" };
    return tones[String(category).toUpperCase()] || "cleanup";
  }

  // The picture: the organizer's poster, else the kind's pixel scene
  // stretched to fill the portrait ticket.
  function artInto(box, event) {
    box.textContent = "";
    if (event.poster) {
      var img = document.createElement("img");
      img.src = KOB.api.photoUrl(event.poster);
      img.alt = "";
      img.loading = "lazy";
      img.decoding = "async";
      img.addEventListener("error", function () {
        box.innerHTML = KOB.pixel.scene(event.category);
        fitScene(box);
      });
      box.appendChild(img);
      return;
    }
    box.innerHTML = KOB.pixel.scene(event.category);
    fitScene(box);
  }

  function fitScene(box) {
    var svg = box.querySelector("svg");
    if (svg) { svg.setAttribute("preserveAspectRatio", "xMidYMid slice"); }
  }

  // ---------- one ticket ----------
  // The name first (like a ticket stub); everything else opens on click.
  // Hovering lifts the ticket and shows the heart to save it.

  function statusText(event) {
    if (event.completed) { return KOB.t("Completed"); }
    if (event.joined) { return KOB.t("Joined"); }
    if (event.seatsLeft <= 0) { return KOB.t("Full"); }
    return "";
  }

  function heartButton(event) {
    var heart = document.createElement("button");
    heart.type = "button";
    heart.className = "ticket-heart";
    var saved = favorites.indexOf(event.id) !== -1;
    heart.setAttribute("aria-pressed", saved ? "true" : "false");
    heart.setAttribute("aria-label", KOB.t(saved ? "Remove {event} from favorites" : "Save {event} to favorites",
      { event: event.title }));
    heart.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 20.6 4.1 12.9A5.1 5.1 0 0 1 12 6.4a5.1 5.1 0 0 1 7.9 6.5z"/></svg>';
    heart.addEventListener("click", function (e) {
      e.stopPropagation();
      toggleFavorite(event, heart);
    });
    return heart;
  }

  function ticket(event) {
    var card = document.createElement("article");
    card.className = "ticket tone-" + tone(event.category) +
      (event.completed ? " is-completed" : "") +
      (favorites.indexOf(event.id) !== -1 ? " is-saved" : "");
    card.id = "event-" + event.id;

    var open = document.createElement("button");
    open.type = "button";
    open.className = "ticket-face";
    open.setAttribute("aria-haspopup", "dialog");
    open.setAttribute("aria-label", event.title + ", " + dateLabel(event.date) +
      (statusText(event) ? ", " + statusText(event) : ""));

    var art = document.createElement("span");
    art.className = "ticket-art";
    artInto(art, event);
    open.appendChild(art);

    var state = statusText(event);
    if (state) {
      var pill = document.createElement("span");
      pill.className = "ticket-pill";
      pill.textContent = state;
      open.appendChild(pill);
    }

    var foot = document.createElement("span");
    foot.className = "ticket-foot";
    var when = document.createElement("span");
    when.className = "ticket-when";
    when.textContent = dateLabel(event.date);
    foot.appendChild(when);
    var name = document.createElement("span");
    name.className = "ticket-name";
    name.textContent = event.title;
    name.setAttribute("translate", "no");
    foot.appendChild(name);
    open.appendChild(foot);
    open.addEventListener("click", function () { openDetails(event.id); });

    card.appendChild(open);
    card.appendChild(heartButton(event));
    return card;
  }

  function categoryName(category) {
    var names = { "CLEANUP": "Clean-up", "FUN RUN": "Fun run",
      "FUNDRAISING": "Fundraising", "AWARENESS": "Awareness" };
    return names[String(category).toUpperCase()] || category;
  }

  function render() {
    el.list.textContent = "";
    var shown = filter === "saved"
      ? events.filter(function (e) { return favorites.indexOf(e.id) !== -1; })
      : events;
    el.empty.hidden = !(events.length === 0);
    el.savedEmpty.hidden = !(filter === "saved" && events.length > 0 && shown.length === 0);
    el.favCount.textContent = String(favorites.filter(function (id) { return findEvent(id); }).length);
    shown.forEach(function (event, i) {
      var card = ticket(event);
      card.style.animationDelay = Math.min(i, 8) * 40 + "ms";
      el.list.appendChild(card);
    });
  }

  // ---------- favorites (saved by Java in data/favorites.txt) ----------

  function loadFavorites() {
    return KOB.api.favorites(KOB.session.token).then(function (reply) {
      if (!KOB.isOk(reply)) { return; }
      var csv = KOB.fields(reply)[1] || "NONE";
      favorites = csv === "NONE" ? [] : csv.split(",");
    });
  }

  function toggleFavorite(event, heart) {
    var on = favorites.indexOf(event.id) === -1;
    heart.disabled = true;
    KOB.api.favoriteEvent(KOB.session.token, event.id, on).then(function (reply) {
      heart.disabled = false;
      if (!KOB.isOk(reply)) {
        var card = document.getElementById("event-" + event.id);
        if (card) { flash(card, KOB.errorMessage(reply)); }
        return;
      }
      if (on) { favorites.push(event.id); }
      else { favorites = favorites.filter(function (id) { return id !== event.id; }); }
      render();
      var fresh = document.querySelector("#event-" + event.id + " .ticket-heart");
      if (fresh) {
        fresh.focus({ preventScroll: true });
        if (on) { fresh.classList.add("is-popping"); }
      }
      if (el.dialog.open && openId === event.id) { fillDialog(event); }
    });
  }

  // A short message pinned to one ticket (errors only; never an alert box).
  function flash(card, message) {
    var old = card.querySelector(".ticket-flash");
    if (old) { old.remove(); }
    var p = document.createElement("p");
    p.className = "ticket-flash";
    p.setAttribute("role", "alert");
    p.textContent = message;
    card.appendChild(p);
    setTimeout(function () { p.remove(); }, 5000);
  }

  // ---------- the details dialog ----------

  var openId = "";

  function fact(term, value) {
    var row = document.createElement("div");
    var dt = document.createElement("dt");
    dt.textContent = KOB.t(term);
    var dd = document.createElement("dd");
    dd.textContent = value;
    row.appendChild(dt);
    row.appendChild(dd);
    return row;
  }

  function openDetails(id) {
    var event = findEvent(id);
    if (!event) { return; }
    openId = id;
    el.dialogMessage.hidden = true;
    fillDialog(event);
    if (typeof el.dialog.showModal === "function") { el.dialog.showModal(); }
    else { el.dialog.setAttribute("open", ""); }
  }

  function closeDetails() {
    if (typeof el.dialog.close === "function") { el.dialog.close(); }
    else { el.dialog.removeAttribute("open"); }
  }

  function dialogMessage(text, ok) {
    el.dialogMessage.textContent = text;
    el.dialogMessage.classList.toggle("is-ok", !!ok);
    el.dialogMessage.setAttribute("role", ok ? "status" : "alert");
    el.dialogMessage.hidden = text === "";
  }

  function fillDialog(event) {
    el.dialog.className = "event-dialog tone-" + tone(event.category) +
      (event.completed ? " is-completed" : "");
    artInto(el.dialogArt, event);
    el.dialogKicker.textContent = KOB.t(categoryName(event.category)) + " · " + KOB.eventDate(event.date);
    el.dialogTitle.textContent = event.title;

    el.dialogFacts.textContent = "";
    var where = KOB.mapView.regencyOf(event.lat, event.lng, event.title);
    el.dialogFacts.appendChild(fact("Location", where || KOB.t("Meeting point not set")));
    el.dialogFacts.appendChild(fact("Date", KOB.eventDate(event.date)));
    el.dialogFacts.appendChild(fact("Available points",
      KOB.t(event.completed ? "{n} pts (paid)" : "{n} pts on completion", { n: event.points })));
    el.dialogFacts.appendChild(fact("Current seats", event.count + "/" + event.cap +
      (event.seatsLeft <= 0 && !event.completed ? " · " + KOB.t("full") : "")));

    // Seat meter: Java's count over Java's capacity, painted as a bar.
    el.dialogSeats.textContent = "";
    var bar = document.createElement("span");
    bar.className = "seat-fill";
    bar.style.width = (event.cap > 0 ? Math.min(100, event.count / event.cap * 100) : 0) + "%";
    el.dialogSeats.appendChild(bar);
    el.dialogSeats.setAttribute("role", "img");
    el.dialogSeats.setAttribute("aria-label", KOB.t("{count} of {cap} places taken", { count: event.count, cap: event.cap }));

    el.dialogActions.textContent = "";
    var join = document.createElement("button");
    join.type = "button";
    join.className = "btn primary join-btn";
    if (event.completed) {
      join.textContent = KOB.t(event.joined ? "Completed · points paid" : "Event completed");
      join.disabled = true;
    } else if (event.joined) {
      join.textContent = KOB.t("Joined");
      join.disabled = true;
      join.classList.add("is-joined");
    } else if (event.seatsLeft <= 0) {
      // Java's EventFullException is the rule; with nothing left to join the
      // button says so plainly instead of offering a refused click.
      join.textContent = KOB.t("Event is full");
      join.disabled = true;
    } else {
      join.textContent = KOB.t("Join event");
      join.addEventListener("click", function () { joinEvent(event, join); });
    }
    el.dialogActions.appendChild(join);

    var saved = favorites.indexOf(event.id) !== -1;
    var save = document.createElement("button");
    save.type = "button";
    save.className = "btn quiet save-btn" + (saved ? " is-saved" : "");
    save.setAttribute("aria-pressed", saved ? "true" : "false");
    save.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 20.6 4.1 12.9A5.1 5.1 0 0 1 12 6.4a5.1 5.1 0 0 1 7.9 6.5z"/></svg>';
    save.appendChild(document.createTextNode(KOB.t(saved ? "Saved" : "Save")));
    save.addEventListener("click", function () { toggleFavorite(event, save); });
    el.dialogActions.appendChild(save);

    if (event.lat !== 0 || event.lng !== 0) {
      var map = document.createElement("a");
      map.className = "link event-map";
      map.href = "#map";
      map.textContent = KOB.t("See the meeting point on the map");
      map.addEventListener("click", function () {
        closeDetails();
        if (KOB.pages.map && KOB.pages.map.showEvent) {
          KOB.pages.map.showEvent(event.id);
        }
      });
      el.dialogActions.appendChild(map);
    }

    el.dialogOrg.textContent = "";
    el.dialogOrg.hidden = !canManage(event);
    if (canManage(event)) { el.dialogOrg.appendChild(organizerControls(event)); }
  }

  // The organizer's controls on their own event: points (until it is
  // completed), mark complete (pays every participant) and the poster.
  function organizerControls(event) {
    var box = document.createElement("div");
    box.className = "org-controls";
    var head = document.createElement("h4");
    head.textContent = KOB.t("Organizer tools");
    box.appendChild(head);

    box.appendChild(posterControls(event));

    if (event.completed) {
      var done = document.createElement("p");
      done.className = "org-done";
      done.textContent = KOB.t("You completed this event. Its points were paid.");
      box.appendChild(done);
      return box;
    }

    var form = document.createElement("form");
    form.className = "points-form";
    form.noValidate = true;
    var label = document.createElement("label");
    label.className = "field";
    var span = document.createElement("span");
    span.className = "field-label";
    span.textContent = KOB.t("Points (0–200)");
    var input = document.createElement("input");
    input.className = "input";
    input.type = "number";
    input.min = "0";
    input.max = "200";
    input.step = "1";
    input.value = String(event.points);
    input.setAttribute("aria-label", KOB.t("Points for {event}", { event: event.title }));
    label.appendChild(span);
    label.appendChild(input);
    form.appendChild(label);
    var save = document.createElement("button");
    save.className = "btn quiet";
    save.type = "submit";
    save.textContent = KOB.t("Save points");
    form.appendChild(save);
    form.addEventListener("submit", function (e) {
      e.preventDefault();
      savePoints(event, input, save);
    });
    box.appendChild(form);

    var complete = document.createElement("button");
    complete.className = "btn quiet complete-btn";
    complete.type = "button";
    complete.textContent = KOB.t("Mark event complete");
    complete.addEventListener("click", function () { confirmComplete(event, complete); });
    box.appendChild(complete);
    return box;
  }

  // Change or remove the cover poster: uploaded like any photo
  // (POST /api/photo), then attached with /api/setEventPoster.
  function posterControls(event) {
    var row = document.createElement("div");
    row.className = "poster-row";
    var input = document.createElement("input");
    input.type = "file";
    input.accept = "image/jpeg,image/png";
    input.className = "sr-only";
    input.id = "poster-file-" + event.id;
    var pick = document.createElement("label");
    pick.className = "btn quiet";
    pick.setAttribute("for", input.id);
    pick.textContent = KOB.t(event.poster ? "Change poster" : "Add a poster");
    row.appendChild(input);
    row.appendChild(pick);
    input.addEventListener("change", function () {
      if (!input.files || !input.files[0]) { return; }
      var file = input.files[0];
      input.value = "";
      pick.classList.add("is-busy");
      uploadPoster(file).then(function (result) {
        if (result.error) { pick.classList.remove("is-busy"); dialogMessage(result.error, false); return; }
        return KOB.api.setEventPoster(KOB.session.token, event.id, result.name).then(function (reply) {
          pick.classList.remove("is-busy");
          afterPoster(event.id, reply);
        });
      });
    });
    if (event.poster) {
      var remove = document.createElement("button");
      remove.type = "button";
      remove.className = "btn quiet";
      remove.textContent = KOB.t("Remove poster");
      remove.addEventListener("click", function () {
        remove.disabled = true;
        KOB.api.setEventPoster(KOB.session.token, event.id, "").then(function (reply) {
          afterPoster(event.id, reply);
        });
      });
      row.appendChild(remove);
    }
    return row;
  }

  function afterPoster(eventId, reply) {
    if (!KOB.isOk(reply)) { dialogMessage(KOB.errorMessage(reply), false); return; }
    refreshEvent(eventId).then(function () {
      dialogMessage(KOB.t(KOB.apiMessage(reply)) + ".", true);
    });
  }

  // Reads a chosen poster file and uploads it. Resolves to
  // { name } (the stored photo name) or { error }.
  function uploadPoster(file) {
    var lower = (file.name || "").toLowerCase();
    var okType = file.type === "image/jpeg" || file.type === "image/png"
      || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
    if (!okType) { return Promise.resolve({ error: KOB.t("Only .jpg and .png photos can be used.") }); }
    if (file.size > 5 * 1024 * 1024) {
      return Promise.resolve({ error: KOB.t("That photo is larger than 5 MB — please pick a smaller one.") });
    }
    return new Promise(function (resolve) {
      var reader = new FileReader();
      reader.onload = function () {
        KOB.api.uploadPhoto(KOB.session.token, new Uint8Array(reader.result)).then(function (reply) {
          if (!KOB.isOk(reply)) { resolve({ error: KOB.errorMessage(reply) }); return; }
          resolve({ name: KOB.fields(reply)[1] || "" });
        });
      };
      reader.onerror = function () {
        resolve({ error: KOB.t("That file could not be read — try picking it again.") });
      };
      reader.readAsArrayBuffer(file);
    });
  }

  function savePoints(event, input, button) {
    if (busy) { return; }
    busy = true;
    button.disabled = true;
    button.textContent = KOB.t("Saving…");
    KOB.api.setEventPoints(KOB.session.token, event.id, input.value.trim()).then(function (reply) {
      busy = false;
      button.disabled = false;
      button.textContent = KOB.t("Save points");
      if (!KOB.isOk(reply)) { dialogMessage(KOB.errorMessage(reply), false); return; }
      refreshEvent(event.id).then(function () {
        dialogMessage(KOB.apiMessage(reply) + ".", true);
      });
    });
  }

  // Completing pays points and cannot be undone, so it asks once, in place
  // (no browser dialog): the button turns into "Confirm" for a few seconds.
  function confirmComplete(event, button) {
    if (busy) { return; }
    if (button.getAttribute("data-armed") !== "yes") {
      button.setAttribute("data-armed", "yes");
      button.textContent = KOB.t(event.count === 1
        ? "Confirm: pay {n} pts to {count} volunteer"
        : "Confirm: pay {n} pts to {count} volunteers", { n: event.points, count: event.count });
      button.classList.add("is-armed");
      setTimeout(function () {
        if (button.isConnected && button.getAttribute("data-armed") === "yes") {
          button.removeAttribute("data-armed");
          button.textContent = KOB.t("Mark event complete");
          button.classList.remove("is-armed");
        }
      }, 6000);
      return;
    }
    busy = true;
    button.disabled = true;
    button.textContent = KOB.t("Completing…");
    KOB.api.completeEvent(KOB.session.token, event.id).then(function (reply) {
      busy = false;
      if (!KOB.isOk(reply)) {
        button.disabled = false;
        button.removeAttribute("data-armed");
        button.classList.remove("is-armed");
        button.textContent = KOB.t("Mark event complete");
        dialogMessage(KOB.errorMessage(reply), false);
        return;
      }
      // OK|Event completed|PaidCount|Points - Java's numbers, echoed.
      var f = KOB.fields(reply);
      refreshEvent(event.id).then(function () {
        dialogMessage(KOB.t(f[2] === "1"
          ? "Completed. {count} volunteer received {n} points."
          : "Completed. {count} volunteers received {n} points.", { count: f[2], n: f[3] }), true);
      });
      KOB.session.refresh().then(KOB.renderUser);
    });
  }

  function load() {
    return Promise.all([KOB.api.events(), loadFavorites()]).then(function (results) {
      var reply = results[0];
      if (reply.indexOf("ERROR|") === 0) {
        showPageError(KOB.errorMessage(reply));
        el.empty.hidden = true;
        return;
      }
      showPageError("");
      events = readEvents(reply);
      render();
      if (el.dialog.open && openId) {
        var event = findEvent(openId);
        if (event) { fillDialog(event); }
      }
    });
  }

  // Re-reads the list after a change and refreshes the grid and, when it
  // is open, the dialog - the person keeps their place on the page.
  function refreshEvent(eventId) {
    return KOB.api.events().then(function (reply) {
      if (reply.indexOf("ERROR|") === 0) { return; }
      events = readEvents(reply);
      render();
      var event = findEvent(eventId);
      if (event && el.dialog.open && openId === eventId) { fillDialog(event); }
    });
  }

  // ---------- joining ----------

  function joinEvent(event, button) {
    if (busy) { return; }
    busy = true;
    button.disabled = true;
    button.textContent = KOB.t("Joining…");

    KOB.api.joinEvent(KOB.session.token, event.id).then(function (reply) {
      busy = false;
      if (!KOB.isOk(reply)) {
        button.disabled = false;
        button.textContent = KOB.t("Join event");
        // Java's own words: "Event is already full!" / "Already joined this event".
        dialogMessage(KOB.errorMessage(reply), false);
        return;
      }
      refreshEvent(event.id).then(function () {
        dialogMessage(KOB.t("You joined {event}.", { event: event.title }), true);
      });
      // +20 JOIN_EVENT may have moved the points; re-read them from Java.
      KOB.session.refresh().then(KOB.renderUser);
    });
  }

  // ---------- trash logger ----------

  function logTrash() {
    if (busy) { return; }
    showLogError("");

    var weight = el.logWeight.value.trim();
    if (weight === "") {
      showLogError("Type how many kilograms you collected.");
      return;
    }
    var event = el.logEvent.value;
    if (!event) {
      showLogError("Pick the cleanup you logged this bag from.");
      return;
    }

    busy = true;
    el.logSend.disabled = true;
    el.logSend.textContent = "Logging…";

    KOB.api.logTrash(KOB.session.token, event, el.logType.value, weight)
      .then(function (reply) {
        busy = false;
        el.logSend.disabled = false;
        el.logSend.textContent = "Log collected trash";
        if (!KOB.isOk(reply)) {
          showLogError(KOB.errorMessage(reply));
          return;
        }
        var f = KOB.fields(reply);
        // Java's arithmetic, echoed: OK|45|Level 1|Bali Scout|Streak|Multiplier
        el.logGain.textContent = KOB.t("{n} points", { n: f[1] });
        el.logMeta.textContent = "· " + (f[2] || "") + " · " + KOB.t(f[3] || "");
        var streak = parseInt(f[4], 10) || 0;
        el.logStreak.hidden = streak < 1;
        if (streak >= 1) {
          el.logStreak.textContent = "🔥 " + KOB.t("Day {n} of your streak · points ×{x} today",
            { n: streak, x: f[5] || "1" });
        }
        el.logGainBox.hidden = false;
        el.logGainBox.classList.remove("is-new");
        void el.logGainBox.offsetWidth;
        el.logGainBox.classList.add("is-new");
        KOB.session.refresh().then(KOB.renderUser);
      });
  }

  // ---------- create event (organizer) ----------

  function openCreate() {
    pickPoint = null;
    el.formTitle.value = "";
    el.formDate.value = "";
    el.formCap.value = "";
    el.formPoints.value = "";
    el.formCategory.value = "CLEANUP";
    el.formWhere.textContent = "No meeting point picked yet.";
    clearPoster();
    showFormError("");
    el.formSheet.hidden = false;
  }

  function closeCreate() {
    el.formSheet.hidden = true;
  }

  function pickOnMap() {
    if (KOB.pages.map && KOB.pages.map.pickForCreate) {
      KOB.pages.map.pickForCreate(function (point) {
        pickPoint = point;
        el.formWhere.textContent = KOB.t("Meeting point: {place}", {
          place: (KOB.mapView.regencyOf(point.lat, point.lng) || "Bali") + " (" +
            point.lat.toFixed(4) + ", " + point.lng.toFixed(4) + ")" });
        // Back to the form with the pin remembered.
        el.formSheet.hidden = false;
        location.hash = "#events";
        KOB.showTab("events");
      });
    }
    // The sheet closes so the person can see the map they are choosing on.
    el.formSheet.hidden = true;
    location.hash = "#map";
    KOB.showTab("map");
  }

  function submitCreate() {
    if (busy) { return; }
    // No local validation: Java replies with the exact reason
    // (blank title, non-numeric capacity) and it is shown verbatim.
    var title = el.formTitle.value.trim();
    var date = el.formDate.value;
    var cap = el.formCap.value.trim();

    busy = true;
    el.formSend.disabled = true;
    el.formSend.textContent = "Creating…";

    var category = el.formCategory.value;
    var points = el.formPoints.value.trim();
    var point = pickPoint ? { lat: pickPoint.lat, lng: pickPoint.lng } : null;
    // The poster (if any) is uploaded first; its stored name goes with the event.
    var upload = posterFile ? uploadPoster(posterFile) : Promise.resolve({ name: "" });
    upload.then(function (result) {
      if (result.error) { return "ERROR|InvalidInput|" + result.error; }
      return KOB.api.createEvent(KOB.session.token, title, category, date, cap, point, points, result.name);
    }).then(function (reply) {
        busy = false;
        el.formSend.disabled = false;
        el.formSend.textContent = "Add event";
        if (!KOB.isOk(reply)) {
          showFormError(KOB.errorMessage(reply));
          return;
        }
        closeCreate();
        clearPoster();
        load().then(function () {
          var fresh = document.getElementById("event-" + (KOB.fields(reply)[1] || ""));
          if (fresh && fresh.scrollIntoView) { fresh.scrollIntoView({ block: "center" }); }
        });
        // +50 HOST_EVENT for the organizer; re-read from Java.
        KOB.session.refresh().then(KOB.renderUser);
      });
  }

  function clearPoster() {
    posterFile = null;
    if (el.posterPreview.src) { URL.revokeObjectURL(el.posterPreview.src); }
    el.posterPreview.removeAttribute("src");
    el.posterPreview.hidden = true;
  }

  function pickPoster(file) {
    clearPoster();
    posterFile = file;
    el.posterPreview.src = URL.createObjectURL(file);
    el.posterPreview.hidden = false;
  }

  function setFilter(name) {
    filter = name;
    document.querySelectorAll(".filter-chip").forEach(function (chip) {
      var on = chip.getAttribute("data-filter") === name;
      chip.classList.toggle("is-on", on);
      chip.setAttribute("aria-checked", on ? "true" : "false");
    });
    render();
  }

  // ---------- impact report (organizer) ----------

  function generateReport() {
    if (busy) { return; }
    busy = true;
    el.reportSend.disabled = true;
    el.reportSend.textContent = "Gathering…";

    KOB.api.report(KOB.session.token).then(function (reply) {
      busy = false;
      el.reportSend.disabled = false;
      el.reportSend.textContent = "Generate impact report";
      if (!KOB.isOk(reply)) {
        el.reportBody.hidden = false;
        el.reportBody.textContent = KOB.errorMessage(reply);
        return;
      }
      // OK|Total trash collected: 4.5 kg|Cleaned spots: 1|Top volunteer: …
      // The field separator is a line separator in the report itself.
      var lines = KOB.fields(reply).slice(1).join("|").split("|");
      el.reportBody.textContent = "";
      lines.forEach(function (line) {
        var row = document.createElement("p");
        row.textContent = line;
        el.reportBody.appendChild(row);
      });
      el.reportBody.hidden = false;
    });
  }

  // ---------- setup ----------

  function fillEventSelect() {
    if (!el.logEvent) { return; }
    var previous = el.logEvent.value;
    el.logEvent.textContent = "";
    events.forEach(function (event) {
      var option = document.createElement("option");
      option.value = event.id;
      option.textContent = event.title + " · " + dateLabel(event.date);
      el.logEvent.appendChild(option);
    });
    if (previous) { el.logEvent.value = previous; }
  }

  function start() {
    fillEventSelect();
    return load().then(fillEventSelect);
  }

  function collect() {
    el = {
      list: document.getElementById("events-list"),
      empty: document.getElementById("events-empty"),
      pageError: document.getElementById("events-error"),
      logEvent: document.getElementById("log-event"),
      logType: document.getElementById("log-type"),
      logWeight: document.getElementById("log-weight"),
      logSend: document.getElementById("log-send"),
      logGainBox: document.getElementById("log-gain"),
      logGain: document.getElementById("log-gain-points"),
      logMeta: document.getElementById("log-gain-meta"),
      logError: document.getElementById("log-error"),
      logStreak: document.getElementById("log-gain-streak"),
      savedEmpty: document.getElementById("saved-empty"),
      favCount: document.getElementById("fav-count"),
      dialog: document.getElementById("event-dialog"),
      dialogArt: document.getElementById("dialog-art"),
      dialogKicker: document.getElementById("dialog-kicker"),
      dialogTitle: document.getElementById("dialog-title"),
      dialogFacts: document.getElementById("dialog-facts"),
      dialogSeats: document.getElementById("dialog-seats"),
      dialogActions: document.getElementById("dialog-actions"),
      dialogOrg: document.getElementById("dialog-org"),
      dialogMessage: document.getElementById("dialog-message"),
      posterInput: document.getElementById("create-poster"),
      posterPreview: document.getElementById("create-poster-preview"),
      formSheet: document.getElementById("create-sheet"),
      formTitle: document.getElementById("create-title"),
      formDate: document.getElementById("create-date"),
      formCap: document.getElementById("create-cap"),
      formPoints: document.getElementById("create-points"),
      formCategory: document.getElementById("create-category"),
      formWhere: document.getElementById("create-where"),
      formSend: document.getElementById("create-send"),
      formError: document.getElementById("create-error"),
      reportSend: document.getElementById("impact-send"),
      reportBody: document.getElementById("impact-body")
    };

    el.logSend.addEventListener("click", logTrash);
    el.logWeight.addEventListener("keydown", function (e) {
      if (e.key === "Enter") { e.preventDefault(); logTrash(); }
    });

    document.getElementById("create-open").addEventListener("click", openCreate);
    document.getElementById("create-close").addEventListener("click", closeCreate);
    el.formSend.addEventListener("click", submitCreate);
    document.getElementById("create-pick").addEventListener("click", pickOnMap);

    el.reportSend.addEventListener("click", generateReport);

    document.getElementById("dialog-close").addEventListener("click", closeDetails);
    // A click on the dimmed backdrop (outside the dialog box) closes it.
    el.dialog.addEventListener("click", function (e) {
      if (e.target === el.dialog) { closeDetails(); }
    });
    el.dialog.addEventListener("close", function () {
      var card = document.querySelector("#event-" + openId + " .ticket-face");
      openId = "";
      if (card) { card.focus({ preventScroll: true }); }
    });
    document.querySelectorAll(".filter-chip").forEach(function (chip) {
      chip.addEventListener("click", function () { setFilter(chip.getAttribute("data-filter")); });
    });
    el.posterInput.addEventListener("change", function () {
      if (this.files && this.files[0]) { pickPoster(this.files[0]); }
      this.value = "";
    });
  }

  document.addEventListener("DOMContentLoaded", collect);

  KOB.pages.events = { onShow: start };

  return {
    reload: load
  };
})();
