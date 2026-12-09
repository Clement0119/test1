// ==================== pixel.js ====================
// Subak redesign: small pixel-art pictures drawn as inline SVG, for the two
// things the backend has no images for (team decision D9):
//   * avatars  - one per role, skin tone varied by the user's ID
//   * scenes   - one Bali illustration per event category
// Pure presentation: nothing here reads or decides points, roles or rules.

"use strict";

var KOB = KOB || {};

KOB.pixel = (function () {

  // Turns rows of palette letters into one <svg> with a <rect> per run of
  // equal pixels (keeps the markup small). "." is transparent.
  function svg(rows, palette, label) {
    var height = rows.length;
    var width = rows[0].length;
    var parts = [];
    for (var y = 0; y < height; y++) {
      var row = rows[y];
      var x = 0;
      while (x < width) {
        var ch = row.charAt(x);
        var run = 1;
        while (x + run < width && row.charAt(x + run) === ch) { run++; }
        if (ch !== "." && palette[ch]) {
          parts.push('<rect x="' + x + '" y="' + y + '" width="' + run +
            '" height="1" fill="' + palette[ch] + '"/>');
        }
        x += run;
      }
    }
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + width + " " + height +
      '" shape-rendering="crispEdges" role="img" aria-label="' + label + '">' +
      parts.join("") + "</svg>";
  }

  // ---------- avatars ----------

  var FACE = [
    "..kssssssk..",
    "..ksessesk..",
    "..kssssssk..",
    "..kssmmssk..",
    "...kssssk...",
    "..cccssccc..",
    ".cccccccccc.",
    ".cccccccccc."
  ];

  var HATS = {
    // udeng, the Balinese head cloth, knotted at the front
    LOCAL: ["....wwww....", "...wwwwwww..", "..wwwwwwwwa.", "..khhhhhhk.."],
    // wide sun hat
    TOURIST: ["...tttttt...", "...tttttt...", "tttttttttttt", "..khhhhhhk.."],
    // hair with a marigold headband
    ORGANIZER: ["............", "...hhhhhh...", "..hhhhhhhh..", "..kaaaaaak.."],
    // uniform cap with a visor
    GOV: ["............", "...nnnnnn...", "..nnnnnnnn..", "..nnnnnnnnnn"]
  };

  var SHIRTS = { LOCAL: "#3E8E5E", TOURIST: "#E2577A", ORGANIZER: "#8A66BD", GOV: "#2C3E78" };
  var SKINS = ["#F1C9A5", "#D9A27A", "#A86E4A"];

  function hash(text) {
    var h = 0;
    text = String(text || "");
    for (var i = 0; i < text.length; i++) { h = (h * 31 + text.charCodeAt(i)) >>> 0; }
    return h;
  }

  function avatar(role, seed) {
    role = HATS[role] ? role : "LOCAL";
    var rows = HATS[role].concat(FACE.slice());
    if (role === "TOURIST") {
      rows[5] = "..kggggggk..";          // sunglasses over the eye row
    }
    var palette = {
      k: "#1F1230", s: SKINS[hash(seed) % SKINS.length], e: "#1F1230", m: "#7A2E3A",
      h: "#2A1A12", w: "#F4EEFB", a: "#F2A93B", t: "#E8C66A", n: "#1E2A55",
      g: "#1F1230", c: SHIRTS[role]
    };
    return svg(rows, palette, "Avatar");
  }

  // ---------- scenes (48 x 24) ----------

  var W = 48;
  var H = 24;

  function blank(fill) {
    var grid = [];
    for (var y = 0; y < H; y++) {
      var row = [];
      for (var x = 0; x < W; x++) { row.push(fill); }
      grid.push(row);
    }
    return grid;
  }

  function set(grid, x, y, ch) {
    if (x >= 0 && x < W && y >= 0 && y < H) { grid[y][x] = ch; }
  }

  function sky(grid) {
    for (var y = 0; y < H; y++) {
      var ch = y < 4 ? "a" : y < 8 ? "b" : y < 12 ? "c" : "d";
      for (var x = 0; x < W; x++) { grid[y][x] = ch; }
    }
  }

  function sun(grid, cx, cy, r) {
    for (var y = cy - r; y <= cy + r; y++) {
      for (var x = cx - r; x <= cx + r; x++) {
        if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) { set(grid, x, y, "s"); }
      }
    }
  }

  function palm(grid, x, base) {
    for (var y = base - 7; y <= base; y++) { set(grid, x + ((base - y) > 4 ? 1 : 0), y, "t"); }
    var top = base - 8;
    [[-3, 1], [-2, 0], [-1, 0], [0, -1], [1, 0], [2, 0], [3, 1], [4, 2], [-4, 2]].forEach(function (o) {
      set(grid, x + 1 + o[0], top + o[1], "g");
    });
  }

  function beach(grid) {
    sky(grid);
    sun(grid, 34, 8, 3);
    for (var y = 12; y < 16; y++) {
      for (var x = 0; x < W; x++) { grid[y][x] = (x + y * 3) % 9 === 0 ? "w" : "o"; }
    }
    for (y = 16; y < H; y++) {
      for (x = 0; x < W; x++) { grid[y][x] = "y"; }
    }
    palm(grid, 6, 17);
    // a rubbish bag waiting to be picked up
    ["..kk..", ".kppk.", "kppppk", "kppppk", ".kkkk."].forEach(function (row, i) {
      for (var j = 0; j < row.length; j++) {
        if (row.charAt(j) !== ".") { set(grid, 38 + j, 17 + i, row.charAt(j)); }
      }
    });
  }

  function terraces(grid) {
    sky(grid);
    sun(grid, 40, 5, 2);
    for (var band = 0; band < 6; band++) {
      var top = 9 + band * 2.6;
      for (var x = 0; x < W; x++) {
        var edge = Math.round(top + Math.sin((x + band * 5) / 6) * 1.4);
        for (var y = edge; y < H; y++) { set(grid, x, y, band % 2 === 0 ? "g" : "l"); }
        set(grid, x, edge, "w");
      }
    }
    palm(grid, 30, 12);
    palm(grid, 39, 13);
  }

  function temple(grid) {
    sky(grid);
    sun(grid, 24, 9, 4);
    for (var y = 18; y < H; y++) {
      for (var x = 0; x < W; x++) { grid[y][x] = "l"; }
    }
    // the split gate (candi bentar): two stepped towers with a gap
    var steps = [[6, 18], [5, 15], [4, 12], [3, 9], [2, 6], [1, 4]];
    [14, 28].forEach(function (left, side) {
      steps.forEach(function (s, i) {
        var width = s[0] + 1;
        for (var yy = s[1]; yy < 18; yy++) {
          for (var xx = 0; xx < width; xx++) {
            var gx = side === 0 ? left + (6 - width) + xx : left + xx;
            set(grid, gx, yy, i % 2 === 0 ? "k" : "p");
          }
        }
      });
    });
  }

  function penjor(grid) {
    sky(grid);
    for (var y = 15; y < H; y++) {
      for (var x = 0; x < W; x++) { grid[y][x] = y === 15 ? "l" : "g"; }
    }
    // the bamboo pole raised for Galungan, bending over at the top
    for (y = 4; y < 22; y++) { set(grid, 14, y, "t"); }
    for (var i = 0; i < 12; i++) { set(grid, 14 + i, 4 - Math.round(Math.sqrt(i) * 0.9) + Math.floor(i * i / 30), "t"); }
    for (i = 0; i < 4; i++) { set(grid, 26, 4 + i, "y"); set(grid, 25, 6 + i, "s"); set(grid, 27, 6 + i, "s"); }
    for (y = 8; y < 21; y += 3) { set(grid, 13, y, "s"); set(grid, 15, y + 1, "y"); }
    sun(grid, 38, 9, 3);
  }

  function volcano(grid) {
    sky(grid);
    for (var x = 0; x < W; x++) {
      var peak = Math.max(4, Math.abs(x - 24) + 4);
      for (var y = Math.min(H, peak); y < H; y++) { set(grid, x, y, y < 8 ? "w" : "p"); }
    }
    for (x = 0; x < W; x++) {
      for (var yy = 19; yy < H; yy++) { set(grid, x, yy, "g"); }
    }
    palm(grid, 6, 19);
  }

  // A daytime palette that sits on the green theme: pale green sky
  // warming to the horizon, teal sea, green fields and temple stone.
  var SCENE_PALETTE = {
    a: "#A9D8BA", b: "#C4E6CF", c: "#DDF0E3", d: "#F7E7BF",
    s: "#F2A93B", o: "#2F8F9D", w: "#FFFFFF", y: "#E8C66A",
    g: "#2E7D4F", l: "#6BBF59", t: "#7A4E2D", k: "#1E5A3C", p: "#3F7A5A"
  };

  var SCENES = {
    CLEANUP: { draw: beach, label: "Beach at sunset" },
    "FUN RUN": { draw: terraces, label: "Rice terraces" },
    FUNDRAISING: { draw: temple, label: "Temple gate" },
    AWARENESS: { draw: penjor, label: "Penjor pole" },
    OTHER: { draw: volcano, label: "Mount Agung" }
  };

  // The event categories organizers can choose (also the illustration key).
  var CATEGORIES = ["CLEANUP", "FUN RUN", "FUNDRAISING", "AWARENESS"];

  function scene(category) {
    var key = String(category || "").toUpperCase().trim();
    var spec = SCENES[key] || SCENES.OTHER;
    var grid = blank("a");
    spec.draw(grid);
    var rows = grid.map(function (row) { return row.join(""); });
    return svg(rows, SCENE_PALETTE, spec.label);
  }

  return { avatar: avatar, scene: scene, CATEGORIES: CATEGORIES };
})();
