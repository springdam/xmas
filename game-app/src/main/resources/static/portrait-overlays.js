// Portrait dress-up: cartoon pixel sprites drawn on top of the 64x64 selfie before it is saved.
// Each overlay sits in a slot (one overlay per slot at a time) at a default spot that fits a face
// framed inside the guide oval; players nudge it into place. Sprites are rows of palette letters,
// "." is transparent. Nothing here reaches the server except the finished picture.

const PORTRAIT_OVERLAYS = (() => {
  const helmet = (ctx, dx, dy) => {
    // A round visor rim framing the face, deep space in the corners, a glint on the glass.
    const cx = 31.5 + dx, cy = 32.5 + dy;
    for (let y = 0; y < 64; y++) {
      for (let x = 0; x < 64; x++) {
        const d = Math.hypot(x - cx, y - cy);
        let colour = null;
        if (d > 31.5) colour = (x * 7 + y * 13) % 53 === 0 ? "#ffffff" : "#0b1033";
        else if (d > 29.5) colour = "#8d97a8";
        else if (d > 27) colour = "#e9eef5";
        else if (d > 26) colour = "#8d97a8";
        if (colour) {
          ctx.fillStyle = colour;
          ctx.fillRect(x, y, 1, 1);
        }
      }
    }
    ctx.fillStyle = "rgba(255,255,255,0.75)";
    for (const [x, y] of [[12, 18], [13, 16], [14, 14], [15, 13], [16, 12], [18, 11]]) ctx.fillRect(x + dx, y + dy, 1, 2);
    ctx.fillStyle = "#d42a2a";
    ctx.fillRect(28 + dx, 2 + dy, 8, 2);   // mission patch on the rim
  };

  return [
    {
      id: "sunglasses", label: "SHADES", slot: "eyes", x: 15, y: 23,
      palette: { G: "#2b2b2b", K: "#0d0d0d", W: "#ffffff" },
      rows: [
        "GGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGG",
        "..GKWWKKKKKKKG......GKWWKKKKKKKG..",
        "..GKWKKKKKKKKG......GKWKKKKKKKKG..",
        "..GKKKKKKKKKKG......GKKKKKKKKKKG..",
        "...GKKKKKKKKG........GKKKKKKKKG...",
        "....GGGGGGGG..........GGGGGGGG....",
      ],
    },
    {
      id: "mustache", label: "MUSTACHE", slot: "mouth", x: 22, y: 36,
      palette: { D: "#3b2414", B: "#5c3a22" },
      rows: [
        "DD......DDDD......DD",
        "DD...DDDBBBBDDD...DD",
        ".DDDDDDDBBBBDDDDDDD.",
        "..DDDDDDD..DDDDDDD..",
        "...DDDD......DDDD...",
      ],
    },
    {
      id: "crown", label: "CROWN", slot: "head", x: 18, y: 1,
      palette: { Y: "#f2c12e", O: "#a8790a", R: "#d42a2a", U: "#2f5fd0", W: "#fff6c8" },
      rows: [
        ".W.......W........W.......W.",
        ".YY.....YYY......YYY.....YY.",
        ".YYY...YYYYY....YYYYY...YYY.",
        ".YYYY.YYYYYYY..YYYYYYY.YYYY.",
        ".YYYYYYYYYYYYYYYYYYYYYYYYYY.",
        ".YYRYYYYYUYYYYYYYYRYYYYYUYY.",
        ".YRRRYYYUUUYYYYYYRRRYYYUUUY.",
        ".YYRYYYYYUYYYYYYYYRYYYYYUYY.",
        ".OOOOOOOOOOOOOOOOOOOOOOOOOO.",
      ],
    },
    {
      id: "beret", label: "BERET", slot: "head", x: 14, y: 4,
      palette: { g: "#5a6b2e", G: "#2e3618", Y: "#f2c12e" },
      rows: [
        "........gggggggggggg............",
        ".....ggggggggggggggggggg........",
        "...gggggggggggggggggggggggg.....",
        "..ggggYYggggggggggggggggggggg...",
        ".gggggYYgggggggggggggggggggggggg",
        ".gggggggggggggggggggggggggggggg.",
        "GGGGGGGGGGGGGGGGGGGGGGGGGGGGGG..",
        ".GGGGGGGGGGGGGGGGGGGGGGGGGGGG...",
      ],
    },
    {
      id: "cap", label: "GENERAL", slot: "head", x: 14, y: 0,
      palette: { C: "#3f4a2a", K: "#121212", Y: "#f2c12e", R: "#b01e1e" },
      rows: [
        "......CCCCCCCCCCCCCCCCCCCCCCCC......",
        "...CCCCCCCCCCCCCCCCCCCCCCCCCCCCCC...",
        ".CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC.",
        ".CCCCCCCCCCCCCCCYYYYCCCCCCCCCCCCCCC.",
        "..CCCCCCCCCCCCCYYRRYYCCCCCCCCCCCCC..",
        "...CCCCCCCCCCCCCYYYYCCCCCCCCCCCCC...",
        "....KKKKKKKKKKKKKKKKKKKKKKKKKKKK....",
        "....YYYYYYYYYYYYYYYYYYYYYYYYYYYY....",
        "....KKKKKKKKKKKKKKKKKKKKKKKKKKKK....",
        ".....KKKKKKKKKKKKKKKKKKKKKKKKKK.....",
        "......KKKKKKKKKKKKKKKKKKKKKKKK......",
      ],
    },
    {
      id: "medals", label: "MEDALS", slot: "chest", x: 33, y: 54,
      palette: { R: "#d42a2a", W: "#ffffff", U: "#2f5fd0", Y: "#f2c12e", G: "#2e9e4a", O: "#a8790a" },
      rows: [
        "RWWWR.UYYYU.GRRRG.YUUUY",
        "RWWWR.UYYYU.GRRRG.YUUUY",
        "RWWWR.UYYYU.GRRRG.YUUUY",
        ".RWR...UYU...GRG...YUY.",
        "..O.....O.....O.....O..",
        ".YYY...YYY...YYY...YYY.",
        "YYOYY.YYOYY.YYOYY.YYOYY",
        ".YYY...YYY...YYY...YYY.",
      ],
    },
    {
      id: "eyepatch", label: "EYEPATCH", slot: "eyes", x: 17, y: 17,
      palette: { K: "#0d0d0d", G: "#2b2b2b" },
      rows: [
        "KK................................",
        "..KKK.............................",
        ".....KKK..........................",
        "........KKK.......................",
        "...........KKK....................",
        "..............KKK.................",
        "..................KKKKKKKKKKKKKKKK",
        ".................KKGKKKKKKKKK.....",
        ".................KGKKKKKKKKKK.....",
        ".................KKKKKKKKKKKK.....",
        "..................KKKKKKKKKK......",
        "...................KKKKKKKK.......",
      ],
    },
    {
      id: "santa", label: "SANTA HAT", slot: "head", x: 12, y: 0,
      palette: { R: "#d42a2a", r: "#9e1b1b", W: "#ffffff", w: "#d9dee6" },
      rows: [
        "..............................WWW.......",
        "......................RRRR...WWWwW......",
        "..................RRRRRRRRRRRRWWwWW.....",
        "..............RRRRRRRRRRRRRRrr.WWW......",
        "...........RRRRRRRRRRRRRRRRr............",
        ".........RRRRRRRRRRRRRRRRRr.............",
        ".......RRRRRRRRRRRRRRRRRRRRr............",
        "......RRRRRRRRRRRRRRRRRRRRRRrr..........",
        ".....RRRRRRRRRRRRRRRRRRRRRRRRrr.........",
        "....RRRRRRRRRRRRRRRRRRRRRRRRRRrr........",
        "....WWWWWWWWWWWWWWWWWWWWWWWWWWWWWW......",
        "...WWwWWWWWwWWWWWWwWWWWWWwWWWWWWwWW.....",
        "....WWWWWWWWWWWWWWWWWWWWWWWWWWWWWW......",
      ],
    },
    { id: "helmet", label: "ASTRONAUT", slot: "frame", x: 0, y: 0, draw: helmet },
  ];
})();

/**
 * Sprites are drawn this much bigger than their rows, grown around the middle of the face oval
 * (the sprite x/y above are for scale 1). The helmet frames the whole picture and keeps its size.
 */
const PORTRAIT_OVERLAY_SCALE = 1.44;
const PORTRAIT_FACE_CENTRE = { x: 31.7, y: 30.4 };

/** The sprite at 1 pixel per letter. */
function portraitSprite(overlay) {
  const canvas = document.createElement("canvas");
  canvas.width = overlay.rows[0].length;
  canvas.height = overlay.rows.length;
  const ctx = canvas.getContext("2d");
  overlay.rows.forEach((row, y) => {
    for (let x = 0; x < row.length; x++) {
      const colour = overlay.palette[row[x]];
      if (!colour) continue;
      ctx.fillStyle = colour;
      ctx.fillRect(x, y, 1, 1);
    }
  });
  return canvas;
}

/** Draws one overlay onto a 64x64 portrait context, moved by (dx, dy) pixels. */
function drawPortraitOverlay(ctx, overlay, dx = 0, dy = 0) {
  if (overlay.draw) {
    overlay.draw(ctx, dx, dy);
    return;
  }
  const sprite = portraitSprite(overlay);
  const width = Math.round(sprite.width * PORTRAIT_OVERLAY_SCALE);
  const height = Math.round(sprite.height * PORTRAIT_OVERLAY_SCALE);
  const { x: cx, y: cy } = PORTRAIT_FACE_CENTRE;
  // Grown hats and medals would poke out of the picture: start them just inside it.
  const x = Math.max(0, Math.min(64 - width, Math.round(cx + (overlay.x - cx) * PORTRAIT_OVERLAY_SCALE)));
  const y = Math.max(0, Math.min(64 - height, Math.round(cy + (overlay.y - cy) * PORTRAIT_OVERLAY_SCALE)));
  ctx.save();
  ctx.imageSmoothingEnabled = false;   // nearest neighbour: stays blocky pixel art
  ctx.drawImage(sprite, x + dx, y + dy, width, height);
  ctx.restore();
}

/** A small icon canvas of an overlay, for its picker button. */
function portraitOverlayIcon(overlay) {
  if (!overlay.draw) {
    const sprite = portraitSprite(overlay);
    sprite.className = "overlay-icon";
    return sprite;
  }
  const canvas = document.createElement("canvas");
  canvas.className = "overlay-icon";
  canvas.width = canvas.height = 64;
  overlay.draw(canvas.getContext("2d"), 0, 0);
  return canvas;
}
