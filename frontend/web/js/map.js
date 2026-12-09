// ==================== map.js ====================
// Phase 4: the map page for the web client.
//
// Thin client rule holds here too: this file never decides whether a spot is
// dirty, bin or cleaned, never counts points and never invents a location.
// It splits Java's pipe lines and draws what they say. `0|0` means "location
// unknown", so the pin falls back to a named area and is labelled approximate,
// for every client.
//
// Subak redesign: two layers. The page opens on the pixel island (the nine
// regencies, each with a count of its spots); choosing a regency opens the
// real map (Leaflet + OpenStreetMap, tinted for the night palette) with all
// the tools. A BIN / TRASH switch picks which spots the pins show, and
// hovering, focusing or first-tapping a pin shows a small preview card
// with its photo before the full details sheet.

"use strict";

KOB.mapView = (function () {
  // Bali strait, wide enough to show the whole island on a phone.
  var BALI = [-8.65, 115.20];
  var BALI_ZOOM = 11;

  // Java writes 0|0 when it has no coordinates. These are the area centres
  // the backend uses, so a pin from an old report still lands somewhere
  // sensible instead of in the Gulf of Guinea.
  var AREAS = {
    KUTA: [-8.7180, 115.1686],
    LEGIAN: [-8.7040, 115.1670],
    SEMINYAK: [-8.6905, 115.1574],
    PETITENGET: [-8.6750, 115.1550],
    CANGGU: [-8.6478, 115.1385],
    KEROBOKAN: [-8.6600, 115.1650],
    DENPASAR: [-8.6705, 115.2126],
    SANUR: [-8.7050, 115.2620],
    JIMBARAN: [-8.7900, 115.1650],
    "NUSA DUA": [-8.7950, 115.2300],
    "TANJUNG BENOA": [-8.7500, 115.2200],
    ULUWATU: [-8.8290, 115.0850],
    BINGIN: [-8.8100, 115.1070],
    UBUD: [-8.5069, 115.2625],
    TABANAN: [-8.5390, 115.1260],
    JATILUWIH: [-8.3700, 115.1000],
    BEDUGUL: [-8.2900, 115.1700],
    MUNDUK: [-8.2600, 115.0700],
    LOVINA: [-8.1600, 115.0300],
    AMED: [-8.3400, 115.6600],
    "PADANG BAI": [-8.5330, 115.5100],
    SIDEMEN: [-8.4400, 115.4400],
    "NUSA PENIDA": [-8.7300, 115.5400],
    LEMBONGAN: [-8.6800, 115.4500],
    CANDIDASA: [-8.5100, 115.5700],
    KINTAMANI: [-8.2400, 115.3700],
    SINGARAJA: [-8.1100, 115.0900],
    GIANYAR: [-8.5400, 115.3300],
    KLUNGKUNG: [-8.5400, 115.4000],
    GILIMANUK: [-8.1600, 114.4400]
  };

  // Regency of each named area (for grouping pins on the pixel island).
  var AREA_REGENCY = {
    KUTA: "Badung", LEGIAN: "Badung", SEMINYAK: "Badung", PETITENGET: "Badung",
    CANGGU: "Badung", KEROBOKAN: "Badung", JIMBARAN: "Badung", "NUSA DUA": "Badung",
    "TANJUNG BENOA": "Badung", ULUWATU: "Badung", BINGIN: "Badung",
    DENPASAR: "Denpasar", SANUR: "Denpasar",
    UBUD: "Gianyar", GIANYAR: "Gianyar",
    TABANAN: "Tabanan", JATILUWIH: "Tabanan", BEDUGUL: "Tabanan",
    MUNDUK: "Buleleng", LOVINA: "Buleleng", SINGARAJA: "Buleleng",
    AMED: "Karangasem", "PADANG BAI": "Karangasem", SIDEMEN: "Karangasem", CANDIDASA: "Karangasem",
    "NUSA PENIDA": "Klungkung", LEMBONGAN: "Klungkung", KLUNGKUNG: "Klungkung",
    KINTAMANI: "Bangli",
    GILIMANUK: "Jembrana"
  };

  // The nine regencies: marker position on the 650 x 388 pixel map (the
  // centre of each regency's highlight image) and the real-map view the
  // marker opens.
  var REGENCIES = [
    { name: "Buleleng", file: "buleleng", x: 268, y: 68, centre: [-8.20, 114.98], zoom: 10 },
    { name: "Jembrana", file: "jembrana", x: 126, y: 124, centre: [-8.33, 114.62], zoom: 10 },
    { name: "Tabanan", file: "tabanan", x: 329, y: 183, centre: [-8.45, 115.12], zoom: 11 },
    { name: "Badung", file: "badung", x: 381, y: 250, centre: [-8.70, 115.17], zoom: 11 },
    { name: "Denpasar", file: "denpasar", x: 407, y: 296, centre: [-8.67, 115.22], zoom: 13 },
    { name: "Gianyar", file: "gianyar", x: 437, y: 204, centre: [-8.52, 115.31], zoom: 11 },
    { name: "Bangli", file: "bangli", x: 467, y: 113, centre: [-8.30, 115.36], zoom: 11 },
    { name: "Klungkung", file: "klungkung", x: 551, y: 303, centre: [-8.66, 115.48], zoom: 11 },
    { name: "Karangasem", file: "karangasem", x: 561, y: 152, centre: [-8.38, 115.55], zoom: 11 }
  ];
  var ISLAND_W = 650;
  var ISLAND_H = 388;

  var mode = "trash";            // "trash" (dirty + cleaned) or "bin"; events always show
  var layer = "island";          // "island" or "detail"
  var regionIndex = null;        // Uint8Array, regency number per pixel (0 = sea)
  var hoverRegency = null;
  var peekEntry = null;
  var peekShowTimer = null;
  var peekHideTimer = null;
  var photoCache = {};           // photo name -> "ok" | "missing"
  var finePointer = window.matchMedia("(pointer: fine)").matches;
  // A tap also fires mouseover and focus, so a touch is remembered for a
  // moment and those two then stay quiet; the tap itself decides.
  var lastTouch = 0;
  document.addEventListener("pointerdown", function (e) {
    if (e.pointerType === "touch" || e.pointerType === "pen") { lastTouch = Date.now(); }
  }, true);
  function touchInput() { return Date.now() - lastTouch < 1000; }
  var markers = {};              // entry id -> Leaflet marker

  var map = null;
  var pinLayer = null;
  var mine = null;
  var picked = null;
  var pickedAt = null;   // the draft pin's coordinates, for the report form
  var pickCallback = null; // one-shot: events.js asks for a meeting-point pick
  var entries = [];
  var fitted = false;
  var browseAt = -1;
  var timer = null;
  var tileErrors = 0;
  var tileOffline = false;
  var backendDown = false;
  var banner = { entry: null };
  var reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  var el = {};

  // ---------- small helpers ----------

  function areaPoint(area) {
    var name = String(area || "").toUpperCase().trim();
    if (AREAS[name]) { return AREAS[name]; }
    for (var key in AREAS) {
      if (AREAS.hasOwnProperty(key) && name.indexOf(key) !== -1) { return AREAS[key]; }
    }
    return null;
  }

  // The area whose centre is closest to a tapped point — the suggested name
  // for the report form (nearest known area to the pin).
  // Suggestion only: the person can type any area they want.
  function nearestAreaName(point) {
    if (!point) { return ""; }
    var best = "";
    var bestDistance = Infinity;
    for (var key in AREAS) {
      if (!AREAS.hasOwnProperty(key)) { continue; }
      var centre = AREAS[key];
      var dy = centre[0] - point.lat;
      var dx = (centre[1] - point.lng) * Math.cos(point.lat * Math.PI / 180);
      var distance = dy * dy + dx * dx;
      if (distance < bestDistance) {
        bestDistance = distance;
        best = key;
      }
    }
    return best;
  }

  function number(value) {
    var n = parseFloat(value);
    return isFinite(n) ? n : 0;
  }

  // Regency for a point (nearest named area) or, without coordinates, for
  // a name that contains a known area. Display grouping only.
  function regencyOf(lat, lng, name) {
    if (lat || lng) {
      return AREA_REGENCY[nearestAreaName({ lat: lat, lng: lng })] || "";
    }
    var upper = String(name || "").toUpperCase();
    for (var key in AREA_REGENCY) {
      if (AREA_REGENCY.hasOwnProperty(key) && upper.indexOf(key) !== -1) { return AREA_REGENCY[key]; }
    }
    for (var i = 0; i < REGENCIES.length; i++) {
      if (upper.indexOf(REGENCIES[i].name.toUpperCase()) !== -1) { return REGENCIES[i].name; }
    }
    return "";
  }

  function visible(entry) {
    if (entry.kind === "event") { return true; }
    return mode === "bin" ? entry.kind === "bin" : entry.kind !== "bin";
  }

  // One pipe line per record; the shared KOB.lines() in js/api.js treats
  // EMPTY and ERROR| replies as zero records.
  function timeLabel() {
    return new Intl.DateTimeFormat(KOB.i18n.locale(), { hour: "2-digit", minute: "2-digit" })
      .format(new Date());
  }

  // Java stores event dates as yyyy-mm-dd; show them the reader's way.
  function dateLabel(text) {
    var date = new Date(text + "T00:00:00");
    if (isNaN(date.getTime())) { return text; }
    return new Intl.DateTimeFormat(KOB.i18n.locale(),
      { day: "numeric", month: "short", year: "numeric" }).format(date);
  }

  function moveTo(lat, lng, zoom) {
    if (reduceMotion) { map.setView([lat, lng], zoom); }
    else { map.flyTo([lat, lng], zoom, { duration: 0.6 }); }
  }

  // ---------- records from Java ----------

  // /api/spots: BIN|SpotID|Area|Desc|Bins|NONE|lat|lng
  //             DIRTY|SpotID|Area|Desc|ReporterID|Status|Photo|lat|lng
  function readSpots(text) {
    var out = [];
    KOB.lines(text).forEach(function (line) {
      var f = line.split("|");
      var kind = f[0];
      var isBin = kind === "BIN";
      var isDirty = kind === "DIRTY";
      if (!isBin && !isDirty) { return; }
      if (f.length < (isBin ? 8 : 9)) { return; }

      var lat = number(f[isBin ? 6 : 7]);
      var lng = number(f[isBin ? 7 : 8]);
      var approx = lat === 0 && lng === 0;
      if (approx) {
        var point = areaPoint(f[2]);
        if (point) { lat = point[0]; lng = point[1]; }
        else { lat = BALI[0]; lng = BALI[1]; }
      }

      var status = isDirty ? String(f[5] || "").toUpperCase() : "";
      out.push({
        kind: isBin ? "bin" : (status === "CLEANED" ? "clean" : "dirty"),
        reporter: isDirty ? (f[4] || "") : "",
        regency: "",
        id: f[1],
        area: f[2] || "Unnamed spot",
        desc: f[3] || "",
        extra: isBin ? KOB.t("{type} bins", { type: KOB.t(f[4] || "") }) : KOB.t(status.toLowerCase()),
        photo: isDirty ? (f[6] || "") : "",
        lat: lat,
        lng: lng,
        approx: approx
      });
      out[out.length - 1].regency = regencyOf(lat, lng, f[2]);
    });
    return out;
  }

  // /api/events: EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|Org|Status
  function readEvents(text) {
    var out = [];
    KOB.lines(text).forEach(function (line) {
      var f = line.split("|");
      if (f.length < 9) { return; }
      var lat = number(f[7]);
      var lng = number(f[8]);
      var approx = lat === 0 && lng === 0;
      if (approx) { return; } // an event with no place cannot be pinned
      out.push({
        kind: "event",
        id: f[0],
        area: f[1] || "Cleanup event",
        desc: f[2] || "",
        date: f[3] || "",
        extra: KOB.t("{count} / {cap} joined", { count: f[5] || "0", cap: f[4] || "0" }) +
          (f[3] ? " · " + dateLabel(f[3]) : ""),
        points: f.length >= 12 ? (parseInt(f[9], 10) || 0) : 0,
        completed: f.length >= 12 && f[11] === "COMPLETED",
        photo: "",
        lat: lat,
        lng: lng,
        regency: regencyOf(lat, lng, f[1]),
        approx: false
      });
    });
    return out;
  }

  // ---------- banner: the island's next cleanup ----------
  // The one floating banner the map-app pattern gives us. It always shows a
  // real record from /api/events (the soonest dated cleanup), never a
  // promotion; the arrow simply opens that event's sheet, like a pin tap.

  function nextEvent() {
    var events = entries.filter(function (e) { return e.kind === "event"; });
    if (events.length === 0) { return null; }
    // Java sends the date as written (e.g. 2026-12-08); Date parses that.
    events.sort(function (a, b) { return a.date < b.date ? -1 : 1; });
    return events[0];
  }

  function updateBanner() {
    var entry = backendDown ? null : nextEvent();
    banner.entry = entry;
    if (!entry) { el.bannerRoot.hidden = true; return; }
    el.bannerTitle.textContent = entry.area;
    el.bannerSub.textContent = KOB.t("Next clean-up") + " · " + entry.extra;
    el.bannerRoot.hidden = false;
  }

  function showBannerEvent() {
    if (banner.entry) { openSheet(banner.entry); reveal(banner.entry, 14); }
  }

  // ---------- pins ----------

  // Circular pins with white glyphs (map-app pattern), coloured by what
  // Java says the spot is: rust = needs cleaning, jade = bins, brass =
  // event, sea = cleaned. The CSS draws the glyph.
  // Events usually meet at a reported spot, so an event pin sits up and to
  // the right of its point like a flag; the spot pin under it stays
  // reachable for hover, tap and the preview card.
  function pinIcon(kind) {
    return L.divIcon({
      className: "spot-pin spot-pin--" + kind,
      html: "<span></span>",
      iconSize: [34, 34],
      iconAnchor: kind === "event" ? [-4, 38] : [17, 17]
    });
  }

  var KIND_WORDS = { dirty: "to clean", bin: "bin", clean: "cleaned", event: "clean-up event" };

  function pinLabel(entry) {
    return entry.area + ", " + KOB.t(KIND_WORDS[entry.kind]) +
      (entry.photo && entry.photo !== "NONE" ? ", " + KOB.t("has photo") : "") +
      (entry.approx ? ", " + KOB.t("approximate place") : "");
  }

  function drawPin(entry) {
    var marker = L.marker([entry.lat, entry.lng], {
      icon: pinIcon(entry.kind),
      keyboard: true,
      title: "",
      alt: pinLabel(entry),
      riseOnHover: true,
      zIndexOffset: entry.kind === "dirty" ? 500 : 0
    });
    marker.on("click", function () {
      // Touch: the first tap previews, a second tap (or the card) opens.
      if (touchInput() && (!peekEntry || peekEntry.id !== entry.id)) {
        showPeek(entry, true);
        return;
      }
      hidePeek(true);
      openSheet(entry);
      reveal(entry);
    });
    marker.on("mouseover", function () { if (!touchInput()) { schedulePeek(entry); } });
    marker.on("mouseout", function () { if (!touchInput()) { scheduleHide(); } });
    marker.addTo(pinLayer);
    var node = marker.getElement();
    if (node) {
      node.setAttribute("aria-label", pinLabel(entry));
      node.addEventListener("focus", function () { if (!touchInput()) { showPeek(entry, false); } });
      node.addEventListener("blur", function () { if (!touchInput()) { scheduleHide(); } });
    }
    markers[entry.id + ":" + entry.kind] = marker;
    return marker;
  }

  function render() {
    pinLayer.clearLayers();
    markers = {};
    entries.filter(visible).forEach(drawPin);
    renderIsland();
    // A refresh must not close or move an open preview: re-anchor it to
    // the same spot if it is still there.
    if (peekEntry) {
      var still = null;
      entries.forEach(function (e) { if (e.id === peekEntry.id && e.kind === peekEntry.kind) { still = e; } });
      if (still && visible(still)) { peekEntry = still; placePeek(); } else { hidePeek(true); }
    }
    el.empty.hidden = entries.length > 0 || backendDown;
    el.browse.disabled = entries.length === 0;
    updateStatus();
    // browseAt survives the 5 s refresh: nextSpot() wraps modulo the list
    // length, so a refresh mid-browse resumes where the person left off
    // instead of always restarting at the first pin.
    if (entries.length === 0) { browseAt = -1; }
    updateBanner();

    // Frame the island once, when the first spots arrive; after that the
    // view belongs to the person panning.
    if (!fitted && entries.length > 0 && layer === "detail") {
      fitted = true;
      var bounds = L.latLngBounds(entries.map(function (e) { return [e.lat, e.lng]; }));
      map.fitBounds(bounds, { padding: [42, 42], maxZoom: 12, animate: false });
    }
  }

  // ---------- status line ----------

  function setStatus(text) {
    el.status.textContent = text;
  }

  // plural(3, "{n} bin", "{n} bins") -> "3 bins", in the chosen language.
  function plural(count, one, many) {
    return KOB.t(count === 1 ? one : many, { n: count });
  }

  function updateStatus() {
    if (backendDown) {
      el.status.hidden = false;
      setStatus("Cannot reach the Java backend. Start Main.java, then reload.");
      return;
    }
    if (tileOffline) {
      el.status.hidden = entries.length === 0;
      setStatus("Map tiles are offline. Spots still come from the backend.");
      return;
    }

    // The empty card already says there is nothing; do not say it twice.
    if (entries.length === 0) {
      el.status.hidden = true;
      return;
    }
    el.status.hidden = false;
    var dirty = entries.filter(function (e) { return e.kind === "dirty"; }).length;
    if (layer === "island") {
      var shownCount = entries.filter(function (e) {
        return mode === "bin" ? e.kind === "bin" : e.kind === "dirty";
      }).length;
      setStatus(KOB.t("{what} on the island", {
        what: mode === "bin" ? plural(shownCount, "{n} bin", "{n} bins")
          : plural(shownCount, "{n} spot to clean", "{n} spots to clean") }) +
        " · " + KOB.t("updated {time}", { time: timeLabel() }));
      return;
    }
    var bins = entries.filter(function (e) { return e.kind === "bin"; }).length;
    var events = entries.filter(function (e) { return e.kind === "event"; }).length;

    setStatus(plural(dirty, "{n} spot to clean", "{n} spots to clean") + " · " +
      plural(bins, "{n} bin", "{n} bins") + " · " +
      plural(events, "{n} event", "{n} events") + " · " +
      KOB.t("updated {time}", { time: timeLabel() }));
  }

  // ---------- detail sheet ----------

  function openSheet(entry) {
    hidePeek(true);
    showLayer("detail");
    el.sheetTitle.textContent = entry.area;
    // The report door belongs to the draft-pin sheet; the clean door to a
    // pending dirty spot, and only for a government login.
    el.sheetReport.hidden = true;
    el.sheetClean.hidden = true;
    if (entry.kind === "dirty" && KOB.session.isGov()) {
      el.sheetClean.hidden = false;
      el.sheetClean.onclick = function () {
        KOB.govView.openClean(entry.id, entry.area);
      };
    }

    var meta = KOB.t(entry.kind === "dirty" ? "Dirty spot"
      : entry.kind === "bin" ? "Bin spot"
      : entry.kind === "clean" ? "Cleaned spot"
      : "Clean-up event") + " · " + entry.extra +
      (entry.kind === "event" ? " · " + KOB.t("{n} pts", { n: entry.points }) +
        (entry.completed ? " · " + KOB.t("completed") : "") : "") +
      (entry.reporter ? " · " + KOB.t("reported by {who}", { who: entry.reporter }) : "") +
      (entry.regency ? " · " + entry.regency : "");

    if (entry.approx) {
      meta += " · " + KOB.t("pin placed by area name, not GPS");
    }
    el.sheetMeta.textContent = meta;

    var note = entry.desc;
    el.sheetNote.textContent = note;
    el.sheetNote.hidden = note === "";

    // Photos live behind /api/photo?name=…; a missing file must not break
    // the sheet, so the <img> hides itself and one line says why.
    el.sheetPhotoNote.hidden = true;
    if (entry.photo && entry.photo !== "NONE") {
      el.sheetPhoto.onerror = function () {
        el.sheetPhoto.hidden = true;
        el.sheetPhotoNote.hidden = false;
      };
      el.sheetPhoto.src = KOB.api.photoUrl(entry.photo);
      el.sheetPhoto.alt = KOB.t("Photo of {place}", { place: entry.area });
      el.sheetPhoto.hidden = false;
    } else {
      el.sheetPhoto.hidden = true;
      el.sheetPhoto.removeAttribute("src");
    }

    el.sheetDir.href = "https://www.openstreetmap.org/?mlat=" + entry.lat +
      "&mlon=" + entry.lng + "#map=17/" + entry.lat + "/" + entry.lng;
    el.sheetDir.textContent = "Open in OpenStreetMap";

    el.sheet.hidden = false;
  }

  function closeSheet() {
    el.sheet.hidden = true;
  }

  // ---------- picking a place ----------

  // The events page asks for a meeting-point pick: the next tap on the map
  // is the meeting point, and the one-shot callback carries it back.
  function pickForCreate(callback) {
    pickCallback = callback;
    showLayer("detail");
    if (el.pickNote) {
      el.pickNote.hidden = false;
    }
  }

  function pick(lat, lng) {
    if (pickCallback) {
      var done = pickCallback;
      pickCallback = null;
      if (el.pickNote) { el.pickNote.hidden = true; }
      done({ lat: lat, lng: lng });
      return;
    }
    if (!map) { return; }
    hidePeek(true);
    showLayer("detail");
    if (picked) { map.removeLayer(picked); }
    picked = L.circleMarker([lat, lng], {
      radius: 10,
      weight: 3,
      color: "#E58E1A",
      fillColor: "#FFFFFF",
      fillOpacity: 0.95
    }).addTo(map);
    pickedAt = { lat: lat, lng: lng };

    el.sheetTitle.textContent = "Location picked";
    el.sheetMeta.textContent = lat.toFixed(5) + ", " + lng.toFixed(5) + " · " + KOB.t("draft pin");
    el.sheetNote.textContent = "Add a photo of the litter — the AI checks it and describes it, then the spot goes on the map for everyone.";
    if (KOB.aiView && KOB.aiView.close) { KOB.aiView.close(); }
    el.sheetNote.hidden = false;
    el.sheetPhoto.hidden = true;
    el.sheetPhotoNote.hidden = true;
    el.sheetReport.hidden = false;
    el.sheetDir.href = "https://www.openstreetmap.org/?mlat=" + lat +
      "&mlon=" + lng + "#map=17/" + lat + "/" + lng;
    el.sheetDir.textContent = "Check this place on OpenStreetMap";
    el.sheet.hidden = false;
  }

  // Put the pin in the top third, because the sheet covers the bottom. This
  // answers the tap: the thing tapped is now clearly in view.
  function reveal(entry, zoom) {
    showLayer("detail");
    if (!map || !entry || typeof entry.lat !== "number") { return; }
    var targetZoom = zoom || Math.max(map.getZoom(), 13);
    var point = map.project([entry.lat, entry.lng], targetZoom);
    var centre = map.unproject(
      point.add([0, map.getSize().y * 0.28]), targetZoom);
    if (reduceMotion) { map.setView(centre, targetZoom); }
    else { map.flyTo(centre, targetZoom, { duration: 0.7 }); }
  }

  // Keyboard route to the same information a tap gives: step through pins.
  function nextSpot() {
    var shown = entries.filter(visible);
    if (shown.length === 0) { return; }
    browseAt = (browseAt + 1) % shown.length;
    var entry = shown[browseAt];
    openSheet(entry);
    reveal(entry, 14);
  }

  // Called by js/report.js after a report was accepted: draw the new pin now
  // (not at the next 5 s poll), centre it, and open its sheet so the person
  // sees what everyone else will see. With no coordinates the pin is placed
  // by area name on the next refresh, so only the sheet opens.
  function afterReport(spotId, point) {
    el.sheet.hidden = true;
    refresh().then(function () {
      var mine = null;
      if (spotId) {
        entries.forEach(function (entry) {
          if (entry.id === spotId) { mine = entry; }
        });
      }
      if (mine) {
        openSheet(mine);
        reveal(mine, 14);
        return;
      }
      if (point) { reveal({ lat: point.lat, lng: point.lng }, 14); }
    });
  }

  // Called by js/gov.js after a bin was added or a spot was marked cleaned:
  // refresh now (not at the next 5 s poll) and show the result — the new
  // jade bin pin, or the spot whose colour just changed to sea. With no
  // coordinates (bin placed by area name) only the refresh happens.
  function afterAdd(spotId, point) {
    el.sheet.hidden = true;
    refresh().then(function () {
      var mine = null;
      if (spotId) {
        entries.forEach(function (entry) {
          if (entry.id === spotId) { mine = entry; }
        });
      }
      if (mine) {
        openSheet(mine);
        reveal(mine, 14);
        return;
      }
      if (point) { reveal({ lat: point.lat, lng: point.lng }, 14); }
    });
  }

  // The events page's "See the meeting point on the map" link.
  function showEvent(eventId) {
    var found = null;
    entries.forEach(function (entry) {
      if (entry.kind === "event" && entry.id === eventId) { found = entry; }
    });
    if (found) {
      openSheet(found);
      reveal(found, 14);
    }
  }


  // ---------- the two layers ----------

  // Creates the Leaflet map the first time the real-map layer is shown
  // (it needs a visible box to measure), then keeps it.
  function ensureMap() {
    document.getElementById("map").getBoundingClientRect();
    if (!map) { init(); }
    map.invalidateSize();
  }

  function showLayer(which) {
    if (which === layer && (which === "island" || map)) { return; }
    layer = which;
    el.island.hidden = which !== "island";
    el.detail.hidden = which !== "detail";
    el.page.classList.toggle("is-detail", which === "detail");
    if (which === "detail") {
      ensureMap();
      render();
    } else {
      hidePeek(true);
      closeSheet();
      renderIsland();
    }
  }

  function openRegency(regency) {
    fitted = true;
    showLayer("detail");
    moveTo(regency.centre[0], regency.centre[1], regency.zoom);
  }

  // ---------- the pixel island ----------

  function counts(regencyName) {
    var n = 0;
    entries.forEach(function (e) {
      if (e.regency !== regencyName || e.kind === "event") { return; }
      if (mode === "bin" ? e.kind === "bin" : e.kind === "dirty") { n++; }
    });
    return n;
  }

  function countLabel(n) {
    return mode === "bin"
      ? plural(n, "{n} bin", "{n} bins")
      : plural(n, "{n} spot to clean", "{n} spots to clean");
  }

  var islandBuilt = false;

  function buildIsland() {
    if (islandBuilt) { return; }
    islandBuilt = true;
    REGENCIES.forEach(function (r, i) {
      var button = document.createElement("button");
      button.type = "button";
      button.className = "regency-pin";
      button.style.left = (r.x / ISLAND_W * 100) + "%";
      button.style.top = (r.y / ISLAND_H * 100) + "%";
      button.setAttribute("data-regency", r.name);
      button.innerHTML = '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M1 3h4l1 1h4l1-1h4v11h-4l-1 1H6l-1-1H1z"/><path class="pin-hole" d="M7 5h2v1h1v2H9v1H7V8H6V6h1z"/></svg><span class="regency-count"></span>';
      button.addEventListener("click", function () { openRegency(r); });
      button.addEventListener("mouseenter", function () { highlight(r); });
      button.addEventListener("mouseleave", function () { highlight(null); });
      button.addEventListener("focus", function () { highlight(r); });
      button.addEventListener("blur", function () { highlight(null); });
      el.markers.appendChild(button);
      r.button = button;

      var li = document.createElement("li");
      var item = document.createElement("button");
      item.type = "button";
      item.className = "regency-item";
      item.innerHTML = '<span class="regency-name"></span><span class="regency-num"></span>';
      item.querySelector(".regency-name").textContent = r.name;
      item.addEventListener("click", function () { openRegency(r); closePanelOnNarrow(); });
      item.addEventListener("mouseenter", function () { highlight(r); });
      item.addEventListener("mouseleave", function () { highlight(null); });
      li.appendChild(item);
      el.regencyList.appendChild(li);
      r.item = item;
      r.index = i + 1;
    });

    // Hovering the land itself highlights the regency under the pointer:
    // a per-pixel regency index built once from the nine highlight images.
    buildRegionIndex();
    el.islandArt.addEventListener("mousemove", function (e) {
      var r = regencyAt(e);
      if (r !== hoverRegency) { highlight(r); }
    });
    el.islandArt.addEventListener("mouseleave", function () { highlight(null); });
    el.islandArt.addEventListener("click", function (e) {
      if (e.target.closest && e.target.closest(".regency-pin")) { return; }
      var r = regencyAt(e);
      if (r) { openRegency(r); }
    });

  }

  // ---------- the sidebar: layer switch + regencies ----------
  // One drawer for both layers. On narrow screens it closes itself after a
  // choice so the map is visible again; on desktop it may stay open.

  function setPanel(open) {
    el.panel.classList.toggle("is-open", open);
    el.arrow.setAttribute("aria-expanded", open ? "true" : "false");
    el.scrim.hidden = !open;
    if (open) { el.panelClose.focus(); }
  }

  function panelOpen() { return el.panel.classList.contains("is-open"); }

  function closePanelOnNarrow() {
    if (window.innerWidth < 1024) { setPanel(false); }
  }

  function buildRegionIndex() {
    var base = new Image();
    base.onload = function () {
      var canvas = document.createElement("canvas");
      canvas.width = ISLAND_W;
      canvas.height = ISLAND_H;
      var ctx = canvas.getContext("2d", { willReadFrequently: true });
      try {
        ctx.drawImage(base, 0, 0);
        var basePixels = ctx.getImageData(0, 0, ISLAND_W, ISLAND_H).data;
        var index = new Uint8Array(ISLAND_W * ISLAND_H);
        var loaded = 0;
        REGENCIES.forEach(function (r, i) {
          var img = new Image();
          img.onload = function () {
            ctx.clearRect(0, 0, ISLAND_W, ISLAND_H);
            ctx.drawImage(img, 0, 0);
            var px = ctx.getImageData(0, 0, ISLAND_W, ISLAND_H).data;
            for (var p = 0; p < index.length; p++) {
              if (px[p * 4] !== basePixels[p * 4] || px[p * 4 + 2] !== basePixels[p * 4 + 2]) {
                index[p] = i + 1;
              }
            }
            loaded++;
            if (loaded === REGENCIES.length) { regionIndex = index; }
          };
          img.src = "assets/pixel/map-" + r.file + ".png";
        });
      } catch (err) {
        regionIndex = null;  // canvas unavailable: the markers still work
      }
    };
    base.src = "assets/pixel/map-bali.png";
  }

  function regencyAt(e) {
    if (!regionIndex) { return null; }
    var box = el.islandMap.getBoundingClientRect();
    var x = Math.floor((e.clientX - box.left) / box.width * ISLAND_W);
    var y = Math.floor((e.clientY - box.top) / box.height * ISLAND_H);
    if (x < 0 || y < 0 || x >= ISLAND_W || y >= ISLAND_H) { return null; }
    var n = regionIndex[y * ISLAND_W + x];
    return n ? REGENCIES[n - 1] : null;
  }

  function highlight(r) {
    hoverRegency = r;
    REGENCIES.forEach(function (x) {
      if (x.button) { x.button.classList.toggle("is-hot", x === r); }
      if (x.item) { x.item.classList.toggle("is-hot", x === r); }
    });
    if (r) {
      el.highlight.src = "assets/pixel/map-" + r.file + ".png";
      el.highlight.hidden = false;
      el.panelTitle.textContent = r.name;
      el.panelNote.textContent = KOB.t("{count}. Choose it to open its map.", { count: countLabel(counts(r.name)) });
    } else {
      el.highlight.hidden = true;
      el.panelTitle.textContent = "Bali’s regencies";
      el.panelNote.textContent = "Choose a regency to open its map.";
    }
  }

  function renderIsland() {
    if (!islandBuilt) { return; }
    REGENCIES.forEach(function (r) {
      var n = counts(r.name);
      r.button.querySelector(".regency-count").textContent = n > 0 ? String(n) : "";
      r.button.classList.toggle("has-spots", n > 0);
      r.button.setAttribute("aria-label", KOB.t("{place}: {count}. Open its map.", { place: r.name, count: countLabel(n) }));
      r.item.querySelector(".regency-num").textContent = String(n);
      r.item.setAttribute("aria-label", r.name + ", " + countLabel(n));
    });
    if (hoverRegency) { highlight(hoverRegency); }
  }

  // ---------- BIN / TRASH switch ----------

  function setMode(next) {
    mode = next;
    var bin = mode === "bin";
    el.layerTrash.classList.toggle("is-on", !bin);
    el.layerTrash.setAttribute("aria-checked", bin ? "false" : "true");
    el.layerBin.classList.toggle("is-on", bin);
    el.layerBin.setAttribute("aria-checked", bin ? "true" : "false");
    el.drawerMode.textContent = KOB.t(bin ? "Bins" : "Trash reports");
    el.drawerMode.classList.toggle("is-bin", bin);
    browseAt = -1;
    if (map) { render(); } else { renderIsland(); }
    updateStatus();
  }

  // ---------- the preview card (new) ----------

  function schedulePeek(entry) {
    clearTimeout(peekHideTimer);
    clearTimeout(peekShowTimer);
    peekShowTimer = setTimeout(function () { showPeek(entry, false); }, 150);
  }

  function scheduleHide() {
    clearTimeout(peekShowTimer);
    clearTimeout(peekHideTimer);
    peekHideTimer = setTimeout(function () { hidePeek(false); }, 250);
  }

  function showPeek(entry, byTouch) {
    clearTimeout(peekHideTimer);
    if (!map || layer !== "detail") { return; }
    peekEntry = entry;

    el.peekTitle.textContent = entry.area;
    el.peekChip.textContent = entry.kind === "dirty" ? "To clean"
      : entry.kind === "clean" ? "Cleaned"
      : entry.kind === "bin" ? "Bin" : "Event";
    el.peekChip.className = "chip chip--" + entry.kind;

    var desc = entry.kind === "event"
      ? entry.desc + " · " + entry.extra
      : entry.kind === "bin" ? entry.extra + (entry.desc ? " · " + entry.desc : "")
      : entry.desc;
    el.peekDesc.textContent = desc || "No description";

    var meta = [];
    if (entry.reporter) { meta.push(KOB.t("Reported by {who}", { who: entry.reporter })); }
    if (entry.kind === "event") {
      meta.push(KOB.t("{n} pts", { n: entry.points }) + (entry.completed ? " · " + KOB.t("completed") : ""));
    }
    if (entry.regency) { meta.push(entry.regency); }
    if (entry.approx) { meta.push("approximate place"); }
    el.peekMeta.textContent = meta.join(" · ");

    // Photo: a pixel placeholder first, the photo fades in once loaded;
    // each photo is requested once; a missing one shows "No photo".
    el.peekPhoto.textContent = "";
    el.peekPhoto.className = "peek-photo";
    var name = entry.photo && entry.photo !== "NONE" ? entry.photo : "";
    if (entry.kind === "event") {
      el.peekPhoto.innerHTML = KOB.pixel.scene(entry.desc);
      el.peekPhoto.classList.add("is-art");
    } else if (!name || photoCache[name] === "missing") {
      el.peekPhoto.classList.add("is-empty");
      el.peekPhoto.textContent = "No photo";
    } else {
      el.peekPhoto.classList.add("is-loading");
      var img = new Image();
      img.alt = KOB.t("Photo of {place}", { place: entry.area });
      img.decoding = "async";
      img.onload = function () {
        photoCache[name] = "ok";
        if (peekEntry === entry) {
          el.peekPhoto.classList.remove("is-loading");
          el.peekPhoto.appendChild(img);
        }
      };
      img.onerror = function () {
        photoCache[name] = "missing";
        if (peekEntry === entry) {
          el.peekPhoto.classList.remove("is-loading");
          el.peekPhoto.classList.add("is-empty");
          el.peekPhoto.textContent = "No photo";
        }
      };
      img.src = KOB.api.photoUrl(name);
    }

    el.peek.classList.toggle("is-touch", !!byTouch);
    el.peek.setAttribute("role", byTouch ? "dialog" : "tooltip");
    el.peek.setAttribute("aria-label", KOB.t("Preview: {place}", { place: entry.area }));
    el.peek.hidden = false;
    placePeek();
  }

  // Desktop: above the pin, flipped below / sideways near the edges.
  // Touch: CSS docks the card at the bottom of the map instead.
  function placePeek() {
    if (!peekEntry || !map || el.peek.hidden) { return; }
    if (el.peek.classList.contains("is-touch")) {
      el.peek.style.left = "";
      el.peek.style.top = "";
      return;
    }
    var point = map.latLngToContainerPoint([peekEntry.lat, peekEntry.lng]);
    var mapBox = document.getElementById("map").getBoundingClientRect();
    var pageBox = el.page.getBoundingClientRect();
    var x = point.x + mapBox.left - pageBox.left;
    var y = point.y + mapBox.top - pageBox.top;
    var w = el.peek.offsetWidth;
    var h = el.peek.offsetHeight;
    var left = Math.min(Math.max(8, x - w / 2), pageBox.width - w - 8);
    var top = y - h - 24;
    if (top < 8) { top = y + 24; }
    if (top + h > pageBox.height - 8) { top = Math.max(8, y - h / 2); left = x + 24 + w < pageBox.width ? x + 24 : x - w - 24; }
    // Whatever side it lands on, the card stays fully inside the map.
    left = Math.min(Math.max(8, left), pageBox.width - w - 8);
    top = Math.min(Math.max(8, top), pageBox.height - h - 8);
    el.peek.style.left = left + "px";
    el.peek.style.top = top + "px";
  }

  function hidePeek(now) {
    clearTimeout(peekShowTimer);
    clearTimeout(peekHideTimer);
    if (!now && el.peek.matches(":hover, :focus-within")) { return; }
    peekEntry = null;
    el.peek.hidden = true;
  }

  // ---------- backend ----------

  function refresh() {
    return Promise.all([
      KOB.api.spots(),
      KOB.api.events()
    ]).then(function (replies) {
      var spotsReply = replies[0] || "";
      var eventsReply = replies[1] || "";

      if (spotsReply.indexOf("ERROR|") === 0 || eventsReply.indexOf("ERROR|") === 0) {
        backendDown = true;
        el.pending.hidden = true;
        el.empty.hidden = true;
        updateStatus();
        return;
      }

      backendDown = false;
      entries = readSpots(spotsReply).concat(readEvents(eventsReply));
      if (map) { render(); } else { renderIsland(); updateBanner(); }
      updateStatus();
      updateBanner();
    }).then(function () {
      if (KOB.session.isGov()) { refreshPending(); }
    });
  }

  function refreshPending() {
    KOB.api.pendingCount().then(function (reply) {
      if (reply.indexOf("OK|") !== 0) { el.pending.hidden = true; return; }
      var count = parseInt(reply.split("|")[1], 10) || 0;
      el.pending.textContent = count === 0
        ? "Nothing waiting for a government check"
        : KOB.t(count === 1 ? "{n} report needs a government check" : "{n} reports need a government check", { n: count });
      el.pending.hidden = false;
    });
  }

  // ---------- setup ----------

  function init() {
    if (map) { return; }

    map = L.map("map", {
      zoomControl: false,
      attributionControl: true,
      minZoom: 9,
      maxZoom: 19,
      // Tiles appear as they arrive instead of fading in: one less thing
      // between the data and the screen, and the map never looks empty.
      fadeAnimation: false
    }).setView(BALI, BALI_ZOOM);

    var tiles = L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      className: "night-tiles",
      attribution: "&copy; OpenStreetMap contributors"
    }).addTo(map);

    tiles.on("tileerror", function () {
      tileErrors++;
      if (tileErrors > 2 && !tileOffline) {
        tileOffline = true;
        updateStatus();
      }
    });
    tiles.on("load", function () {
      tileErrors = 0;
      if (tileOffline) { tileOffline = false; updateStatus(); }
    });

    pinLayer = L.layerGroup().addTo(map);

    // The tab was hidden when this map was created, so Leaflet's first size
    // can be wrong (tiles covering only part of the screen). Watch the box
    // and re-measure whenever it really changes.
    var box = document.getElementById("map");
    if (typeof ResizeObserver === "function") {
      new ResizeObserver(function () { map.invalidateSize(); }).observe(box);
    }

    map.on("click", function (event) {
      // Touch: tapping empty map first dismisses an open preview.
      if (peekEntry && el.peek.classList.contains("is-touch")) { hidePeek(true); return; }
      pick(event.latlng.lat, event.latlng.lng);
    });
    map.on("movestart zoomstart", function () { hidePeek(true); });

    // The map is a canvas for pointers; give keyboard users the same tools
    // through the buttons, and say so once.
    el.recentre.addEventListener("click", function () { moveTo(BALI[0], BALI[1], BALI_ZOOM); });
    el.browse.addEventListener("click", nextSpot);
    // The map-pick tool drops a draft pin at the map centre, like the FAB.
    el.pick.addEventListener("click", function () {
      var centre = map.getCenter();
      pick(centre.lat, centre.lng);
    });
    el.close.addEventListener("click", closeSheet);

    // Phase 5: the draft-pin sheet's door into the photo report form.
    // The picked coordinates and the nearest area name travel with it.
    el.sheetReport.addEventListener("click", function () {
      KOB.reportView.open(pickedAt, nearestAreaName(pickedAt));
    });

    // The FAB reports a dirty spot at the map centre: it drops the draft
    // pin there; the sheet's "Report this dirty spot" opens the form.
    el.fab.addEventListener("click", function () {
      var centre = map.getCenter();
      pick(centre.lat, centre.lng);
    });

    // Phase 6: the government bin tool — one more circular control above the
    // FAB's neighbours, same recipe, jade like the pin it creates.
    el.addBin.addEventListener("click", function () {
      var centre = map.getCenter();
      KOB.govView.openBin(
        { lat: centre.lat, lng: centre.lng },
        nearestAreaName({ lat: centre.lat, lng: centre.lng }));
    });

    el.locate.addEventListener("click", function () {
      if (!navigator.geolocation) {
        setStatus("This browser cannot share a location. Pick the spot by tapping the map.");
        return;
      }
      setStatus("Finding your location…");
      navigator.geolocation.getCurrentPosition(function (position) {
        var lat = position.coords.latitude;
        var lng = position.coords.longitude;
        if (mine) { map.removeLayer(mine); }
        mine = L.circleMarker([lat, lng], {
          radius: 8, weight: 3, color: "#FFFFFF", fillColor: "#2E9A62", fillOpacity: 1
        }).addTo(map);
        moveTo(lat, lng, 15);
        updateStatus();
      }, function () {
        setStatus("Location unavailable. Pick the spot by tapping the map.");
      }, { timeout: 8000, maximumAge: 60000 });
    });

    refresh();
  }

  function start() {
    buildIsland();
    if (layer === "detail") { ensureMap(); }
    refresh();

    if (timer) { clearInterval(timer); }
    timer = setInterval(function () {
      if (document.getElementById("page-map").hidden) { return; }
      refresh();
    }, 5000);
  }

  // Cached elements once the document is ready.
  function collect() {
    el = {
      status: document.getElementById("map-status"),
      pending: document.getElementById("map-pending"),
      empty: document.getElementById("map-empty"),
      sheet: document.getElementById("map-sheet"),
      sheetTitle: document.getElementById("sheet-title"),
      sheetMeta: document.getElementById("sheet-meta"),
      sheetNote: document.getElementById("sheet-note"),
      sheetPhoto: document.getElementById("sheet-photo"),
      sheetPhotoNote: document.getElementById("sheet-photo-note"),
      sheetDir: document.getElementById("sheet-dir"),
      sheetReport: document.getElementById("sheet-report"),
      sheetClean: document.getElementById("sheet-clean"),
      pickNote: document.getElementById("map-pick-note"),
      addBin: document.getElementById("map-addbin"),
      close: document.getElementById("sheet-close"),
      recentre: document.getElementById("map-recentre"),
      browse: document.getElementById("map-browse"),
      pick: document.getElementById("map-pick"),
      locate: document.getElementById("map-locate"),
      bannerRoot: document.getElementById("map-banner"),
      bannerTitle: document.getElementById("banner-title"),
      bannerSub: document.getElementById("banner-sub"),
      bannerGo: document.getElementById("banner-go"),
      fab: document.getElementById("map-fab"),
      page: document.getElementById("page-map"),
      island: document.getElementById("island"),
      islandArt: document.querySelector(".island-art"),
      islandMap: document.getElementById("island-map"),
      highlight: document.getElementById("island-highlight"),
      markers: document.getElementById("island-markers"),
      arrow: document.getElementById("island-arrow"),
      panel: document.getElementById("island-panel"),
      panelTitle: document.getElementById("island-panel-title"),
      panelNote: document.getElementById("island-panel-note"),
      regencyList: document.getElementById("regency-list"),
      detail: document.getElementById("map-detail"),
      back: document.getElementById("map-back"),
      panelClose: document.getElementById("island-panel-close"),
      scrim: document.getElementById("panel-scrim"),
      layerTrash: document.getElementById("layer-trash"),
      layerBin: document.getElementById("layer-bin"),
      drawerMode: document.getElementById("drawer-mode"),
      aiOpen: document.getElementById("ai-open"),
      peek: document.getElementById("map-peek"),
      peekPhoto: document.getElementById("peek-photo"),
      peekTitle: document.getElementById("peek-title"),
      peekChip: document.getElementById("peek-chip"),
      peekDesc: document.getElementById("peek-desc"),
      peekMeta: document.getElementById("peek-meta"),
      peekMore: document.getElementById("peek-more")
    };

    el.back.addEventListener("click", function () { showLayer("island"); });
    el.arrow.addEventListener("click", function () { setPanel(!panelOpen()); });
    el.panelClose.addEventListener("click", function () { setPanel(false); el.arrow.focus(); });
    el.scrim.addEventListener("click", function () { setPanel(false); });
    [el.layerTrash, el.layerBin].forEach(function (button) {
      button.addEventListener("click", function () {
        setMode(button.getAttribute("data-mode"));
      });
    });
    el.aiOpen.addEventListener("click", function () {
      if (KOB.aiView && KOB.aiView.open) { KOB.aiView.open(); }
    });
    // The whole banner is the door to the next clean-up, not just its arrow.
    el.bannerRoot.addEventListener("click", showBannerEvent);
    el.peekMore.addEventListener("click", function () {
      var entry = peekEntry;
      if (!entry) { return; }
      hidePeek(true);
      openSheet(entry);
      reveal(entry);
    });
    el.peek.addEventListener("mouseenter", function () { clearTimeout(peekHideTimer); });
    el.peek.addEventListener("mouseleave", function () { scheduleHide(); });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && !el.peek.hidden) { hidePeek(true); }
      if (e.key === "Escape" && panelOpen()) { setPanel(false); el.arrow.focus(); }
    });
    window.addEventListener("resize", placePeek);
  }

  collect();

  // A new language: rebuild the sentences made from pieces.
  KOB.i18n.onChange(function () {
    setMode(mode);
    renderIsland();
    updateBanner();
  });

  // afterReport is registered here too: js/report.js asks the map page to
  // show the new pin as soon as a report is accepted (the 5 s poll would
  // otherwise be the first time it is drawn).
  KOB.pages.map = {
    onShow: start,
    regencyOf: regencyOf,
    afterReport: afterReport,
    afterAdd: afterAdd,
    showEvent: showEvent,
    pickForCreate: pickForCreate
  };

  // Exposed for the phases that come next (gov tools) and for deep tests
  // from the console; none of this changes business rules.
  return {
    refresh: refresh,
    pick: pick,
    nextSpot: nextSpot,
    // report.js calls this after a report was accepted, so the new pin
    // appears immediately and its sheet opens.
    afterReport: afterReport,
    // gov.js calls this after Add Bin / Mark Cleaned; events.js asks for a
    // meeting-point pick and jumps to an event pin.
    afterAdd: afterAdd,
    showEvent: showEvent,
    pickForCreate: pickForCreate,
    // The Leaflet instance, for the photo report and Gov tools that come
    // next: they need the tapped coordinates.
    getMap: function () { return map; },
    regencyOf: regencyOf,
    showLayer: showLayer
  };
})();
