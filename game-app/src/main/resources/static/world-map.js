/* =====================================================================
   The observer screen's world map: a stylised, deliberately coarse world
   in the game's retro look, and where each nation sits on it.
   Coastlines are [longitude, latitude] pairs, projected (equirectangular)
   onto a crop from 135°W to 160°E and 75°N to 45°S.
   ===================================================================== */

const MAP_W = 1180;
const MAP_H = 480;
const MAP_LON0 = -135;
const MAP_LAT0 = 75;
const MAP_SCALE = 4;   // SVG units per degree

/** [longitude, latitude] -> [x, y] in the map's SVG units. */
const mapPoint = ([lon, lat]) => [(lon - MAP_LON0) * MAP_SCALE, (MAP_LAT0 - lat) * MAP_SCALE];

/**
 * Where each nation's marker sits. Roughly the heart of the country, nudged apart where neighbours would
 * otherwise overlap (the UK, France and Denmark; Israel, Saudi Arabia and Iran; Pakistan and India).
 */
const NATION_SPOTS = {
  USA: [-98, 39],
  UK: [-3, 54],
  FRANCE: [2.5, 46.5],
  DENMARK: [10, 56.5],
  RUSSIA: [62, 60],
  ISRAEL: [35, 31],
  SAUDI_ARABIA: [45, 24],
  IRAN: [53, 32.5],
  PAKISTAN: [68, 29],
  INDIA: [79, 21],
  CHINA: [104, 34],
  NORTH_KOREA: [127, 40.5],
  SOUTH_AFRICA: [25, -29],
};

/** Each nation's ISO 3166 alpha-3 code: the map's labels, kept short so close neighbours fit. */
const NATION_CODES = {
  USA: "USA", UK: "GBR", FRANCE: "FRA", DENMARK: "DNK", RUSSIA: "RUS", ISRAEL: "ISR", SAUDI_ARABIA: "SAU",
  IRAN: "IRN", PAKISTAN: "PAK", INDIA: "IND", CHINA: "CHN", NORTH_KOREA: "PRK", SOUTH_AFRICA: "ZAF",
};

const COASTLINES = [
  // North America
  [[-168, 66], [-156, 71], [-140, 70], [-128, 70], [-115, 68], [-95, 72], [-82, 73], [-80, 63], [-90, 57],
    [-78, 52], [-65, 60], [-60, 55], [-56, 52], [-66, 45], [-70, 42], [-75, 38], [-76, 35], [-81, 31], [-80, 25],
    [-82, 27], [-85, 30], [-90, 29], [-97, 27], [-97, 22], [-92, 18], [-88, 21], [-87, 16], [-83, 10], [-78, 8],
    [-80, 7], [-84, 9], [-92, 14], [-105, 20], [-110, 24], [-112, 31], [-117, 32], [-124, 40], [-124, 48],
    [-133, 55], [-145, 60], [-153, 57], [-160, 58], [-165, 62]],
  // Greenland
  [[-55, 60], [-45, 60], [-20, 70], [-18, 77], [-30, 83], [-60, 82], [-72, 78], [-58, 75], [-52, 68]],
  // Iceland
  [[-24, 64], [-13, 65], [-15, 66.5], [-22, 66.5]],
  // South America
  [[-78, 8], [-72, 12], [-62, 11], [-52, 5], [-50, 0], [-35, -5], [-35, -9], [-39, -15], [-41, -22], [-48, -26],
    [-53, -33], [-58, -38], [-63, -41], [-65, -47], [-68, -52], [-72, -54], [-75, -48], [-73, -38], [-71, -30],
    [-70, -18], [-76, -14], [-81, -6], [-80, -1], [-78, 2]],
  // Africa
  [[-17, 21], [-16, 28], [-10, 30], [-6, 36], [10, 37], [11, 33], [20, 31], [25, 32], [32, 31], [34, 28], [38, 18],
    [43, 12], [51, 12], [47, 5], [40, -3], [40, -10], [35, -20], [33, -26], [27, -34], [20, -35], [18, -31],
    [12, -17], [13, -5], [9, 0], [9, 4], [5, 6], [-3, 5], [-8, 4], [-13, 8], [-17, 14]],
  // Madagascar
  [[44, -25], [47, -25], [50, -15], [49, -12], [44, -17]],
  // Eurasia: up the Atlantic coast, east along the Arctic, down the Pacific, west along southern Asia and
  // Arabia, then back along the Mediterranean.
  [[-9, 37], [-9, 43], [-2, 43.5], [-1, 46], [-4.5, 48], [2, 51], [5, 53], [8, 54], [8.5, 57], [10.5, 57.7],
    [12, 55.5], [11, 54], [14, 54], [20, 55], [21, 57], [24, 59.5], [22, 60.5], [21, 62], [25, 65], [22, 65.5],
    [17, 61], [18.5, 59.5], [16, 56], [12.5, 56], [10.5, 59], [5, 58], [5, 62], [14, 67], [20, 70], [28, 71],
    [33, 69], [41, 67], [44, 68.5], [55, 68], [60, 69.5], [70, 73], [80, 73], [100, 77], [115, 74], [130, 72],
    [140, 72.5], [160, 70], [180, 69], [180, 65], [170, 60], [163, 56], [156, 51], [155, 59], [143, 59], [137, 54],
    [141, 48], [135, 43], [130, 42.5], [129, 35], [126, 34.5], [126, 37], [124.5, 40], [121, 39], [122, 37],
    [119, 35], [121.5, 31], [122, 29], [119, 25], [114, 22], [108, 21.5], [106, 19], [109, 12], [105, 9], [103, 10],
    [100, 13], [99, 8], [103, 1.3], [98, 8], [98, 16], [94, 17], [92, 22], [89, 21.5], [86, 20], [80, 15], [80, 10],
    [77, 8], [73, 16], [72.5, 21], [70, 22.5], [67, 24.5], [62, 25], [57, 25.5], [56.5, 27], [52, 27.5], [50, 30],
    [48, 29.5], [50, 26], [51.5, 25], [54, 24], [56.3, 26.3], [59, 22.5], [57, 19], [55, 17], [52, 16], [45, 13],
    [43, 13], [39, 21], [35, 28], [34.5, 29.5], [32.5, 30], [34.3, 31.3], [35, 33], [36, 35.5], [33, 36.5],
    [28, 36.7], [26.5, 39.5], [26, 40.5], [23, 40], [24, 37.8], [21.5, 37], [19.5, 40], [19, 42], [15, 45],
    [13.5, 45.5], [12.5, 44], [16, 41], [18.5, 40], [16, 38], [15.6, 38], [12, 41.5], [10, 44], [7.5, 43.8],
    [3, 43.3], [3, 42], [0, 40], [-0.5, 38.5], [-2, 36.7], [-5.5, 36], [-7, 37]],
  // Great Britain and Ireland
  [[-5.5, 50], [1.5, 51], [1.7, 52.8], [0, 53.5], [-1.5, 55], [-2, 57], [-1.8, 58.6], [-5, 58.6], [-6, 57],
    [-5, 55], [-3, 54.5], [-4.5, 53], [-5.2, 51.7], [-3, 51.4]],
  [[-10, 51.5], [-6, 52], [-6, 54], [-8, 55.2], [-10, 54]],
  // Japan
  [[130, 31], [135, 34], [140, 35], [141.5, 38], [142, 43], [145, 44], [141, 45.5], [139.5, 42], [140, 39],
    [138.5, 37.5], [136, 35.5], [133, 35.5], [130, 34]],
  // Sri Lanka, Taiwan, the Philippines, Borneo, Sumatra and New Guinea, coarsely
  [[80, 9.5], [82, 7.5], [81, 6], [80, 6.5]],
  [[120.5, 22], [122, 25], [121, 25]],
  [[120, 18.5], [122.5, 18.5], [124, 13], [126, 7], [122, 7], [120, 14]],
  [[109, 1.5], [117, 7], [119, 1], [116, -4], [110, -3]],
  [[95, 5.5], [98, 4], [106, -6], [102, -4]],
  [[131, -1], [141, -2.5], [150, -10], [143, -9], [138, -8], [132, -4]],
  // Australia
  [[114, -22], [122, -18], [130, -12], [137, -12], [141, -11], [145, -15], [153, -25], [150, -37], [141, -38.5],
    [135, -35], [129, -31.5], [115, -34], [115, -26]],
];

/** The land as one SVG path, in map units. */
const WORLD_LAND_PATH = COASTLINES.map((shape) => "M" + shape.map((p) => mapPoint(p).map((n) => n.toFixed(1)).join(" ")).join("L") + "Z").join("");

/** The map's static layers: sea, a faint graticule, the land and a pixel dither over it. */
function worldMapSvg() {
  const lines = [];
  for (let lon = -120; lon <= 150; lon += 30) {
    const [x] = mapPoint([lon, 0]);
    lines.push(`<line x1="${x}" y1="0" x2="${x}" y2="${MAP_H}"/>`);
  }
  for (let lat = 60; lat >= -30; lat -= 30) {
    const [, y] = mapPoint([0, lat]);
    lines.push(`<line x1="0" y1="${y}" x2="${MAP_W}" y2="${y}"/>`);
  }
  return `
    <defs>
      <pattern id="mapDither" width="4" height="4" patternUnits="userSpaceOnUse">
        <rect width="2" height="2" class="map-dot"/>
      </pattern>
    </defs>
    <rect class="map-sea" width="${MAP_W}" height="${MAP_H}"/>
    <g class="map-grid">${lines.join("")}</g>
    <path class="map-land" d="${WORLD_LAND_PATH}"/>
    <path class="map-dither" d="${WORLD_LAND_PATH}" fill="url(#mapDither)"/>`;
}
