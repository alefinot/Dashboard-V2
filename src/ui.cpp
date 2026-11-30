#include "dashboard.h"
#include "noisebench.h"
// Font data lives in gfx.cpp only (loadVLWFont / getVLWData120); this file
// never touches the arrays, so the font headers are not included here.

#define MAX_CELLS UI_MAX_CELLS

// Hard bounds guard for config-derived cell counts (issue #6, second line of
// defence). processConfig()/sanitizeDigitCounts() already clamp every *_DIGITS
// param, but a cell array is exactly MAX_CELLS long, so the display must never
// size a fill loop past it even if a count arrives unclamped. The floor of 1
// also keeps the "measure once" latches (which test a 0 count) working.
static inline int clampCells(int n, int lo = 1) {
  if (n < lo) return lo;
  if (n > MAX_CELLS) return MAX_CELLS;
  return n;
}

// Cap a value to the widest number its configured integer digits can print, so
// a right-aligned readout never formats a string wider than the cell array that
// holds it (issue #7). With decimals the ceiling leaves half a unit of headroom
// for "%.*f" rounding, without them it is the all-nines value.
static inline float clampToCells(float v, int intDigits, int decDigits) {
  float hi = powf(10.0f, (float)intDigits) - (decDigits > 0 ? 0.5f : 1.0f);
  return (v > hi) ? hi : v;
}

// Leading characters to drop when a formatted string is still wider than its
// cells. Used as the loop start so the right-align maths "(count - len) + i"
// can never go below 0: the readout shows its low-order digits instead of
// reading cellR[-1] (issue #7, second line of defence).
static inline int cellSkip(int count, int len) {
  return (len > count) ? (len - count) : 0;
}

static constexpr unsigned long STARTUP_RAMP_DURATION_MS = 3000;

// Frame-budget gate for updateBigDisplay(). A 60 FPS slot is 16.6ms, but the
// speed sprite push (~18-20ms at 60MHz SPI) plus the clock (~9ms) plus the
// odo/sidebar/middle-row redraws (~15-30ms) can land in the same frame and
// blow that budget, producing the 35-75ms stutter frames seen in the logs.
// Once a frame has already spent FRAME_DEFER_MS on the top phases, the
// throttle-gated lower-priority components are deferred wholesale to the next
// frame (their REFRESH_* throttles make a one-frame delay invisible). The
// same budget is also checked per group inside the odo/middle band.
static constexpr unsigned long FRAME_DEFER_MS = 10;

// In-band budget check: true while the frame has not yet consumed the whole
// video-frame budget. Used to gate the low-priority redraw groups so that
// odo + sidebars + middle row no longer stack into one 35ms frame.
#define IN_BAND_BUDGET ((millis() - g_tFrame0) < (unsigned long)FRAME_DEFER_MS)

// Pre-rendered 4-bit speed-digit sprite (~10KB framebuffer) plus its loaded
// 120px glyph tables (~30KB), the cached 120px VLW file buffer (~45KB).
// Freed by the display task
// itself (safe point, see processOtaMemRelease) before an OTA pull check so
// the TLS handshake gets big contiguous heap blocks; rebuilt after the check
// finishes.
static LGFX_Sprite sp(&display);
static bool spValid = false;
static bool spBuildAttempted = false;
static bool vlw120Ready = false;
volatile bool otaMemReleaseRequested = false;
volatile bool otaMemReleased = false;

// One-time-per-boot metrics for the 120px speed digits, shared by the sprite
// path and the direct-panel fallback. Cached so a post-OTA rebuild never
// re-parses the VLW font on the display or re-measures every digit.
static bool spdMetricsReady = false;
static int spdCountCached = 0;
static uint16_t w_speed3_max = 0, h_speed_max = 0;
static int16_t refY1 = 0;
static int digitWidth[10] = {0}, digitXOff[10] = {0}, digitRightOff[10] = {0};
static int spdCellR[MAX_CELLS] = {0};

// Every digit renderer indexes its per-glyph metric tables (digitWidth[10],
// ds15_digitXOff[10], ...) with the character minus '0'. Those tables are 10
// entries long and the index is never checked: the values fed to them are all
// non-negative today, so the bug is latent, but a '-', a '?' or one formatting
// change would read outside the table and draw a glyph built from whatever
// sits next to it (issue #31). digitIndex() is the single gate: 0..9 for a
// digit, -1 for anything else, and the callers then leave the cell exactly as
// the ghost/erase pass already painted it.
static inline int digitIndex(char c) {
  return (c >= '0' && c <= '9') ? (c - '0') : -1;
}

static void ensureSpeedMetrics() {
  int want = clampCells(SPEED_DIGITS);
  if (spdMetricsReady && spdCountCached == want) return;
  spdMetricsReady = true;
  // sx1 from getTextBounds() is the left edge of the drawn glyph. This build
  // reports 0 by contract - bounds are advance-based (issue #44) - so
  // digitXOff[] and the cell terms settle on advance-only placement. They are
  // kept because that is exactly where a real per-glyph offset would flow
  // through; today they are a documented zero, not a live correction.
  spdCountCached = want;
  // The 120px VLW gets parsed on the display here, once per boot (cheap when
  // the font cache survives). The sprite build below parses it a second time
  // into the sprite's own glyph tables.
  display.loadVLWFont("/Fonts/DS-DIGIT_120px.vlw");
  {
    int16_t sx1, sy1;
    uint16_t tw, th;
    char mBuf[2] = "0";
    for (int i = 0; i < 10; i++) {
      mBuf[0] = '0' + i;
      display.getTextBounds(mBuf, 0, 0, &sx1, &sy1, &tw, &th);
      digitWidth[i] = tw;
      digitXOff[i] = sx1;
    }
    display.getTextBounds("0", 0, 0, &sx1, &refY1, &tw, &th);
    int refW = digitWidth[8];
    for (int i = 0; i < 10; i++) {
      int diff = refW - digitWidth[i];
      digitRightOff[i] = (diff > 10) ? diff / 5 : 0;
    }
    constexpr int SG = -3;
    int cumX = 0;
    for (int i = 0; i < spdCountCached; i++) {
      char cb[2] = {'8', 0};
      display.getTextBounds(cb, cumX, 0, &sx1, &sy1, &tw, &th);
      spdCellR[i] = cumX + sx1 + tw;
      cumX += sx1 + tw + SG;
    }
    w_speed3_max = cumX - SG;
    h_speed_max = th;
  }
  vlw120Ready = true;
}

// The speed sprite stores the glyphs as true 8-bit grayscale, NOT as a 4-bit
// palette. In LovyanGFX, palette sprites convert a glyph pixel's blended color
// to a stored index with convert_uint32_to_palette4(c) = (c & 0x0F) * 0x11
// (the low 4 bits of the RGB value are grabbed as-is). Along an antialiased
// edge the gray steps wrap around (0xE0 -> index 0 = black, 0xCF -> index 15,
// 0xD0 -> index 0 ...), so the AA ramp is non-monotonic and the digit edges
// render as salt-and-pepper "snow". grayscale_8bit instead stores the
// luminance color_convert<grayscale_t, rgb888_t> directly, which keeps the
// full 256-level AA ramp smooth. Ghost and white are both grayscale (matches
// the default GHOST_COLOR_STR "#666666"); the colored-ghost palette approach
// is dropped because the pixel index it produced is the noisy low-nibble
// above.
static void applySpeedSpritePaint() {
  // 8-bit grayscale needs no palette setup.
}

// Rebuilds the pre-rendered speed-digit sprite after an OTA check or a
// low-heap release dropped it. Runs from loop() at a safe point between frames
// (never during updateBigDisplay), does a single VLW parse into the sprite
// (the digit metrics are cached), and skips the build while an OTA/TLS window
// or memory-saver mode is active. spBuildAttempted latches so a failed
// allocation is only retried after the next release, never every frame.
// The sprite is 8-bit grayscale (twice the ~13KB 4-bit framebuffer, still a
// fraction of the 120px VLW buffers) so the antialiased glyph edges get a
// full 256-level luminance ramp instead of the noisy low-nibble truncation of
// a 4-bit palette sprite.
void ensureSpeedSprite() {
  if (!SHOW_ELEMENT_SPEED || spValid || spBuildAttempted || memSaverActive ||
      otaMemReleaseRequested || otaUpdateInProgress)
    return;
  spBuildAttempted = true;
  ensureSpeedMetrics();
  // bad_alloc guard: the sprite framebuffer is (w+12) x (h+6) 8-bit pixels.
  // Require that much contiguous heap (plus margin) BEFORE attempting the
  // alloc, so a fragmented heap can't trip the uncaught new -> bad_alloc ->
  // abort inside LovyanGFX. If it doesn't fit, stay in the direct-panel
  // fallback (the speed still draws via the 120px VLW font); spBuildAttempted
  // is latched above, so this is only retried after the next mem-saver
  // release (existing behavior).
  {
    uint32_t need = (uint32_t)(w_speed3_max + 12) * (h_speed_max + 6) + 4096;
    if ((unsigned long)ESP.getMaxAllocHeap() < need) {
      logPrintf("Speed sprite skipped: maxAlloc=%lu < need=%lu (fallback)\n",
                (unsigned long)ESP.getMaxAllocHeap(), (unsigned long)need);
      return;
    }
  }
  auto vfd = getVLWData120();
  if (!vfd.data) return;
  sp.setColorDepth(lgfx::color_depth_t::grayscale_8bit);
  sp.setTextDatum(lgfx::textdatum_t::baseline_left);
  if (sp.createSprite(w_speed3_max + 12, h_speed_max + 6)) {
    applySpeedSpritePaint();
    if (sp.loadFont(vfd.data, lgfx::v1::IFont::font_type_t::ft_vlw)) {
      spValid = true;
      logPrintf("Speed sprite rebuilt (%dx%d depth=%d, heap=%lu)\n",
                w_speed3_max + 12, h_speed_max + 6,
                (int)sp.getColorDepth(), (unsigned long)ESP.getFreeHeap());
    }
  }
}

bool speedSpriteValid() { return spValid; }
bool isSpeedFallback() { return SHOW_ELEMENT_SPEED && !spValid && !otaMemReleaseRequested; }

// Called from loop() every frame, before any sprite use: frees the big UI
// buffers when an OTA check has asked for it. Runs in the display task so no
// other task can be using the sprite at the same time.
void processOtaMemRelease() {
  if (!otaMemReleaseRequested || otaMemReleased) return;
  sp.deleteSprite();
  spValid = false;
  spBuildAttempted = false;
  vlw120Ready = false;
  resetVLWFontCache();
  freeVLWData120();
  otaMemReleased = true;
}

// Same release, triggered by the settings save when free heap gets dangerously low
// (the big buffers starve the save and the NVS session). Once active, the
// speed sprite stays freed until the work that asked for it is finished and the dwell
// below has run its course - memSaverExit() hands it back, so a single write no
// longer leaves the panel on the fallback path until the next reboot.
volatile bool memSaverRequested = false;
volatile bool memSaverActive = false;
volatile bool memSaverReleasePending = false;
static uint32_t memSaverSince = 0;  // when the assets were last taken, 0 = not held

// How long the assets stay gone once they have been taken. Without a floor, a save
// that brushes the threshold rebuilds a 25 KB sprite and drops it again on the next
// write, and the panel spends the whole time drawing without its big digits. The
// floor is not a ceiling: a release nobody hands back still comes back by itself.
static constexpr uint32_t MEM_SAVER_DWELL_MS = 30000;

void processMemSaverRelease() {
  if (!memSaverRequested || memSaverActive) return;
  sp.deleteSprite();
  spValid = false;
  spBuildAttempted = false;
  vlw120Ready = false;
  resetVLWFontCache();
  freeVLWData120();
  memSaverActive = true;
  memSaverSince = millis();
  memSaverReleasePending = false;
  logPrintf("MEM SAVER: dropped speed sprite and VLW120 (heap=%lu B)\n",
            (unsigned long)ESP.getFreeHeap());
}

// Called by the task that asked for the release, once its own work is done and its
// response is off the wire. It frees nothing here: the sprite and the 120px font
// belong to the display task, which picks the request up in loop().
void memSaverExit() { memSaverReleasePending = true; }

// Display task only, paired with processMemSaverRelease() in loop(). Clears the
// latch and re-arms the lazy builder, then rebuilds at a safe point before any draw
// - that pass cannot be in the middle of updateBigDisplay.
void processMemSaverRestore() {
  if (!memSaverReleasePending) return;
  const uint32_t held =
      memSaverSince ? (uint32_t)(millis() - memSaverSince) : MEM_SAVER_DWELL_MS;
  if (held < MEM_SAVER_DWELL_MS) return;
  const uint32_t heapBefore = (uint32_t)ESP.getFreeHeap();
  memSaverReleasePending = false;
  memSaverRequested = false;
  memSaverActive = false;
  memSaverSince = 0;
  spBuildAttempted = false;  // re-arm ensureSpeedSprite()
  ensureSpeedSprite();
  logPrintf("[ms-release] held %lums, heap %lu->%lu B, sprite=%d vlw120=%d\n",
            (unsigned long)held, (unsigned long)heapBefore,
            (unsigned long)ESP.getFreeHeap(), speedSpriteValid() ? 1 : 0,
            isVLW120FontReady() ? 1 : 0);
}

// Any caller that caches the grid this measures must clear its cached count on
// layoutReset (see updateBigDisplay): the digit counts can change from the app,
// and a grid measured for the old width places - or truncates - the new value.
static void measureDs15Cells(int *cells, int &totalW, int count, int decimalPos) {
  constexpr int G = 1;
  // Second line of defence against a config value that reached us unclamped:
  // cells[] is always MAX_CELLS long (issue #6).
  count = clampCells(count);
  int16_t bx1, by1;
  uint16_t bw, bh;
  int cumX = 0;
  display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
  for (int i = 0; i < count; i++) {
    char cb[2] = {(i == decimalPos) ? '.' : '8', 0};
    display.getTextBounds(cb, cumX, 0, &bx1, &by1, &bw, &bh);
    cells[i] = cumX + bx1 + bw;
    cumX += bx1 + bw + G;
  }
  totalW = cumX - G;
}

// DS-DIGIT_28px digit metrics, measured once per boot before the time/date
// row uses them for fixed-slot positioning.
static bool ds15Measured = false;
static int ds15_digitWidth[10] = {0}, ds15_digitXOff[10] = {0};
static int16_t ds15_refY1 = 0;
static uint16_t ds15_dotWidth = 0;
static int16_t ds15_dotXOff = 0;

// Time/date rows use fixed 15px slots (DS-DIGIT xAdvance) so values, ghosts and
// separators never shift when the digits change ('1' is much narrower than '8'
// but shares the same slot). Every other 28px readout uses the measured
// measureDs15Cells() grid (15px advance + 1px gap).
static const int ds15PairCells[2] = {15, 30};

// ----------------------------------------------------------------------------
// Per-cell dirty rendering for the 28px seven-segment readouts.
//
// Every readout used to repaint its whole cell grid on any value change: a
// ghost pass over all cells followed by all digits, or a full-width fillRect in
// no-ghost mode. The panel showed a black rectangle (or a ghost flash) even
// when one digit changed. CellRunCache remembers the character currently
// painted in each cell; drawDsCells() compares it with the new string and
// repaints only the cells that differ, erasing the union of the old and new
// glyph boxes so the black box wraps one character and leaves no residue.
//
// The cache is keyed by cell count, decimal position, base X/Y, colour and
// ghost mode, so a layout change, a colour-ramp change or a ghost-mode toggle
// repaints the readout cell by cell in the new state instead of leaving stale
// pixels behind. All storage is fixed-size (no heap).
// ----------------------------------------------------------------------------
struct CellRunCache {
  char shown[UI_MAX_CELLS + 1];  // value character painted per cell, 0 = blank
  int count;                     // cells the cache describes
  int decimalPos;                // cell that carries the '.', -1 when none
  int x;                         // left edge of the cell grid (numAreaX)
  int y;                         // cursor Y passed to setCursor()
  uint16_t color;                // value colour the cells were painted in
  bool ghost;                    // SHOW_GHOST_DIGITS the cells were painted with
  bool valid;
};

// Cursor X of the glyph in one cell. Every readout right-anchors the glyph's
// advance box at cellRight - 2; the advance widths come from the one-time
// DS-DIGIT_28px measurement above.
static int ds15GlyphX(char c, int cellRight) {
  if (c == '.')
    return cellRight - 2 - ds15_dotXOff - ds15_dotWidth;
  int d = digitIndex(c);
  if (d < 0) return cellRight - 2 - ds15_digitXOff[8] - ds15_digitWidth[8];
  return cellRight - 2 - ds15_digitXOff[d] - ds15_digitWidth[d];
}

static int ds15GlyphAdvance(char c) {
  if (c == '.') return ds15_dotWidth;
  int d = digitIndex(c);
  return (d < 0) ? ds15_digitWidth[8] : ds15_digitWidth[d];
}

// DS-DIGIT_28px ink band, relative to a baseline_left cursor: LovyanGFX places a
// VLW glyph's bitmap at (cursorY - dY), so the digits (dY 18, height 18) and the
// decimal point (dY 3, height 3) all paint inside [cursorY - 18, cursorY) - nine
// rows less than the 28px line box the old whole-readout clears used. Erasing
// this band is what keeps a per-character box off the rows below it. The two
// values are measured from the font's own glyph records at boot (see
// measureDs15Ink), so a regenerated .vlw cannot leave the erase box misplaced.
static int ds15InkTop = -18;
static int ds15InkBot = 0;

// Repaint one cell grid. `cells` holds each cell's right edge relative to
// `numAreaX`; `cursorY` is the Y passed to setCursor(), i.e. the baseline of the
// DS-DIGIT line (loadVLWFont selects baseline_left). `dotIndex` is the cell that
// holds the decimal point in the ghost backdrop; -1 means the readout has none
// (the default, `dotIndex` = `decimalPos`, suits every grid built by
// measureDs15Cells()). Returns true when at least one cell was painted.
static bool drawDsCells(LGFX_ST7789_4 &g, CellRunCache &st, const int *cells,
                        int count, int numAreaX, int cursorY, const char *str,
                        uint16_t color, int decimalPos, bool ghost,
                        uint16_t ghostColor, bool forceAll,
                        int dotIndex = -2) {
  if (dotIndex == -2) dotIndex = decimalPos;
  count = clampCells(count);
  const int len = strlen(str);
  char want[UI_MAX_CELLS];
  memset(want, 0, sizeof(want));
  const int skip = cellSkip(count, len);
  for (int i = skip; i < len; i++) {
    int ci = (count - len) + i;
    if (ci < 0 || ci >= count) continue;
    char c = str[i];
    if (c == '.' || digitIndex(c) >= 0) want[ci] = c;
  }

  const bool full = forceAll || !st.valid || st.count != count ||
                    st.decimalPos != dotIndex || st.x != numAreaX ||
                    st.y != cursorY || st.color != color || st.ghost != ghost;

  bool painted = false;
  for (int ci = 0; ci < count; ci++) {
    char oldC = st.valid ? st.shown[ci] : 0;
    char newC = want[ci];
    if (!full && oldC == newC) continue;

    int cellRight = numAreaX + cells[ci];
    int left = 0, right = 0;
    bool haveBox = false;
    auto addBox = [&](char c) {
      if (!c) return;
      int gx = ds15GlyphX(c, cellRight);
      int gr = gx + ds15GlyphAdvance(c);
      if (!haveBox) {
        left = gx;
        right = gr;
        haveBox = true;
      } else {
        if (gx < left) left = gx;
        if (gr > right) right = gr;
      }
    };
    addBox(oldC);
    addBox(newC);
    char ghostC = (ci == dotIndex) ? '.' : '8';
    if (ghost) addBox(ghostC);

    if (haveBox && right > left)
      g.fillRect(left, cursorY + ds15InkTop, right - left,
                 ds15InkBot - ds15InkTop, TFT_BLACK);

    if (ghost) {
      g.setTextColor(ghostColor);
      g.setCursor(ds15GlyphX(ghostC, cellRight), cursorY);
      g.print(ghostC);
    }
    if (newC) {
      g.setTextColor(color);
      g.setCursor(ds15GlyphX(newC, cellRight), cursorY);
      g.print(newC);
    }
    st.shown[ci] = newC;
    painted = true;
  }

  if (full) {
    st.count = count;
    st.decimalPos = dotIndex;
    st.x = numAreaX;
    st.y = cursorY;
    st.color = color;
    st.ghost = ghost;
    st.valid = true;
  }
  return painted;
}

// Bounded copy for the caches below.
static void copyRunText(char *dst, size_t n, const char *src) {
  size_t len = strlen(src);
  if (len > n - 1) len = n - 1;
  memcpy(dst, src, len);
  dst[len] = 0;
}

// ----------------------------------------------------------------------------
// Per-character dirty rendering for the proportional readouts (sidebar
// temperature / fuel, satellite count). There is no fixed cell grid here, so the
// cache stores the last string plus its left edge; a changed character repaints
// from that character to the end of the run, because a proportional glyph whose
// advance changed shifts everything after it. `inkTop`/`inkH` describe the band
// the glyphs really occupy relative to `cursorY`, which keeps the erase box on
// the text instead of the whole font line box.
// ----------------------------------------------------------------------------
struct TextRunCache {
  char shown[20];
  int x;
  int y;
  uint16_t color;
  bool valid;
};

static bool drawTextRun(LGFX_ST7789_4 &g, TextRunCache &st, int anchorX,
                        int cursorY, int align, const char *str,
                        uint16_t color, int inkTop, int inkH, bool forceAll) {
  const int newW = g.textWidth(str);
  const int newX = applyAlign(anchorX, newW, align);
  const size_t maxLen = sizeof(st.shown) - 1;
  const size_t newLen = strlen(str);
  const bool full = forceAll || !st.valid || st.color != color ||
                    st.y != cursorY || st.x != newX || newLen > maxLen;

  if (!full) {
    if (strcmp(st.shown, str) == 0) return false;
    // First character that differs; the whole suffix from there may shift.
    size_t p = 0;
    while (p < newLen && st.shown[p] && st.shown[p] == str[p]) p++;
    char prefix[sizeof(st.shown)];
    if (p > 0) {
      memcpy(prefix, str, p);
      prefix[p] = 0;
    }
    int prefixW = (p > 0) ? g.textWidth(prefix) : 0;
    int x = newX + prefixW;
    int oldTailW = g.textWidth(st.shown + p);
    int newTailW = g.textWidth(str + p);
    int w = (oldTailW > newTailW) ? oldTailW : newTailW;
    if (w > 0 && inkH > 0) g.fillRect(x, cursorY + inkTop, w, inkH, TFT_BLACK);
    if (newTailW > 0) {
      g.setTextColor(color);
      g.setCursor(x, cursorY);
      g.print(str + p);
    }
    copyRunText(st.shown, sizeof(st.shown), str);
    return true;
  }

  // Full repaint: erase the union of the old and new run boxes, then draw the
  // whole string. The union is what makes a width change (a right- or
  // centre-aligned run moves sideways) leave no glyph of the old value behind.
  int oldW = st.valid ? g.textWidth(st.shown) : 0;
  int oldX = st.valid ? st.x : newX;
  int left = (oldX < newX) ? oldX : newX;
  int right = (oldX + oldW > newX + newW) ? (oldX + oldW) : (newX + newW);
  if (right > left && inkH > 0)
    g.fillRect(left, cursorY + inkTop, right - left, inkH, TFT_BLACK);
  if (newLen > 0) {
    g.setTextColor(color);
    g.setCursor(newX, cursorY);
    g.print(str);
  }
  st.x = newX;
  st.y = cursorY;
  st.color = color;
  st.valid = true;
  copyRunText(st.shown, sizeof(st.shown), str);
  return true;
}

// Static text that only needs a redraw when it actually changes. Used for the
// clock/date separators; the caller has already cleared the old position on a
// layout change. Drawing is transparent (single-argument setTextColor), so a
// colour-only change on the same glyph at the same spot repaints identical
// pixels and cannot leave a smudge.
struct StaticTextCache {
  char text[20];
  int x;
  int y;
  uint16_t color;
  bool valid;
};

static bool drawStaticText(LGFX_ST7789_4 &g, StaticTextCache &st, int x, int y,
                           const char *text, uint16_t color, bool force) {
  if (!force && st.valid && st.x == x && st.y == y && st.color == color &&
      strcmp(st.text, text) == 0)
    return false;
  g.setTextColor(color);
  g.setCursor(x, y);
  g.print(text);
  copyRunText(st.text, sizeof(st.text), text);
  st.x = x;
  st.y = y;
  st.color = color;
  st.valid = true;
  return true;
}

// Battery glyph cache: the outline only needs repainting when the glyph moves or
// changes colour; a fill-height change repaints just the rows that moved (see
// drawBatteryIconFill in gfx.cpp). Fixed-size storage, no heap.
struct BatteryIconCache {
  int x;
  int y;
  int fill;
  uint16_t color;
  bool valid;
};

static void drawBatteryIconCached(BatteryIconCache &st, int x, int y,
                                  float voltage, uint16_t color, bool forceAll) {
  const int fill = batteryIconFillHeight(voltage);
  if (forceAll || !st.valid || st.x != x || st.y != y || st.color != color) {
    drawBatteryIcon(x, y, voltage, color);
    st.x = x;
    st.y = y;
    st.color = color;
    st.fill = fill;
    st.valid = true;
    return;
  }
  if (st.fill != fill) {
    drawBatteryIconFill(x, y, st.fill, fill, color);
    st.fill = fill;
  }
}

// A two-digit time/date group: fixed 15px slots, no decimal cell, value colour
// always white, so only the painted value and the ghost mode can dirty a cell.
static void drawDsPair(LGFX_ST7789_4 &g, CellRunCache &st, const char *str,
                       int baseX, int cursorY, bool forceAll) {
  drawDsCells(g, st, ds15PairCells, 2, baseX, cursorY, str, TFT_WHITE, -1,
              SHOW_GHOST_DIGITS, ghost_color, forceAll);
}

// ----------------------------------------------------------------------------
// Weather day/night state. Uses the fetched sunrise/sunset times when
// available, otherwise asks the ambient light sensor, which is the same
// reading auto-brightness dims the panel from.
// ----------------------------------------------------------------------------
// Bounded copy for the weather change cache. The shared weather text fields
// are fixed-size arrays, not Strings (issue #8).
static void copyWeatherText(char *dst, size_t n, const char *src) {
  size_t len = strlen(src);
  if (len > n - 1) len = n - 1;
  memcpy(dst, src, len);
  dst[len] = 0;
}

// "HH:MM" -> minutes since midnight, -1 when the string is not exactly that.
// Hand-rolled instead of sscanf on purpose: newlib's sscanf drags the
// float-capable __ssvfscanf_r (~8.8 KB) into an image that has no float scan
// anywhere, so the only two scanf users in the firmware are parsed by hand.
static int parseHHMM(const char *s) {
  if (strlen(s) < 5) return -1;
  if (s[0] < '0' || s[0] > '9' || s[1] < '0' || s[1] > '9' || s[2] != ':' ||
      s[3] < '0' || s[3] > '9' || s[4] < '0' || s[4] > '9')
    return -1;
  int h = (s[0] - '0') * 10 + (s[1] - '0');
  int m = (s[3] - '0') * 10 + (s[4] - '0');
  if (h > 23 || m > 59) return -1;
  return h * 60 + m;
}

static bool weatherIsNight(const SensorSnapshot &snap) {
  int sunriseMin = parseHHMM(g_weatherData.sunriseTime);
  int sunsetMin = parseHHMM(g_weatherData.sunsetTime);
  if (sunriseMin >= 0 && sunsetMin >= 0) {
    int nowMin = snap.localHour * 60 + snap.minute;
    return (nowMin >= sunsetMin || nowMin < sunriseMin);
  }
  // No sun times yet (the phone has never pushed weather to this unit): the
  // photoresistor decides. Its reading is normalised over the calibrated band
  // exactly the way auto-brightness normalises it (main.cpp), so "dark half of
  // the band" is the same line the panel already starts dimming at, and it
  // moves with a calibration the owner took in their own garage rather than
  // with a clock window somebody guessed at. The smoothed reading is used, not
  // the raw one: a single cloud must not flip the widget's icon. Zero counts as
  // dark — a reading of literally nothing means the sensor has not been read
  // yet, and a sun icon on a unit that has never seen light would be a lie.
  if (LIGHT_SENSOR_BRIGHT_VAL == LIGHT_SENSOR_DARK_VAL) return true;
  return filteredAmbientValue <=
         ((float)LIGHT_SENSOR_DARK_VAL + (float)LIGHT_SENSOR_BRIGHT_VAL) / 2.0f;
}

// Effective weather card size in pixels. The CFG_TABLE band already clamps the
// stored value on every write path; this clamp is about the panel, not the
// input - a unit configured with a smaller DISPLAY_WIDTH/DISPLAY_HEIGHT must not
// have the card run off the screen, and a card shorter than the 16px Conthrax
// text it draws would clip that text. Both callers ask for the same number, so
// the anchor and the dirty rect can never disagree about the card's size.
static void weatherCardSize(int &w, int &h) {
  const int WEATHER_MIN_H = 20;
  w = constrain(WEATHER_WIDTH, 160, DISPLAY_WIDTH);
  h = constrain(WEATHER_HEIGHT, WEATHER_MIN_H, DISPLAY_HEIGHT);
}

void drawWeatherWidget(int wx, int wy, const SensorSnapshot &snap, bool forceDraw);
// Weather card body at an explicit rect with explicit style (widget mode):
// classic's drawWeatherWidget is a thin wrapper over this.
static void drawWeatherWidgetRect(int wx, int wy, int w, int h,
                                  const SensorSnapshot &snap, uint16_t cardBg,
                                  uint16_t borderCol, int radius);
// Widget-mode frame driver (defined after the weather section, end of file).
static void updateWidgetFrame(const SensorSnapshot &snap);

// Place one stat group (icon + 12px icon-to-text gap + text) on a row: the
// group moves to the next row first if it would run past the right edge. The
// returned x is where the group actually sits, and *next is the x just past it
// plus the inter-stat gap; *row advances with the group that moved.
static int weatherPlace(int x, int groupW, int *row, int rows, int left, int right,
                        int gap, int *next) {
  if (x + groupW > right && *row < rows - 1) { (*row)++; x = left; }
  *next = x + groupW + gap;
  return x;
}

// Horizontal placement of the four stat groups: temperature, humidity, wind,
// sunset. Group width = icon extent + 12px icon-to-text gap + measured text.
//
// With one row this is the arrangement the widget has always had: right-anchored
// so the last stat ends 6px inside the card, and the slots share the leftover
// space equally (clamped to 12..24px).
//
// With more rows the groups flow left-to-right and wrap instead of disappearing.
// Row 0 stays the weather-icon + city line, so it starts after the city (capped
// at 130px, as the single-row gap maths always capped it). `used` reports how
// many rows the plan actually occupies; `fits` is false when the groups that are
// switched on cannot be placed at all in that many rows.
struct WeatherStatPlan {
  int x[4];     // icon anchor of each group
  int row[4];   // row each group sits on
  int gap;
  int used;
  bool fits;
};

static WeatherStatPlan planWeatherStats(int wx, int w, int rows, int cityW,
                                        int tempW, int humW, int windW, int sunsetW,
                                        bool showWind, bool showSunset) {
  const int tempIconW = 8, humIconW = 8, windIconW = 11, sunsetIconW = 13;
  WeatherStatPlan p;
  p.x[0] = p.x[1] = p.x[2] = p.x[3] = 0;
  p.row[0] = p.row[1] = p.row[2] = p.row[3] = 0;
  p.gap = 12;
  p.used = 1;
  p.fits = false;

  if (rows == 1) {
    int span0 = (tempIconW + 12 + tempW) + (humIconW + 12 + humW);
    int gaps = 1;
    if (showWind) { span0 += windIconW + 12 + windW; gaps++; }
    if (showSunset) { span0 += sunsetIconW + 12 + sunsetW; gaps++; }

    // Cap city width in the gap calculation so the stats keep their spacing.
    int availW = (w - 6) - 28 - span0;
    int targetCityW = (cityW > 130) ? 130 : cityW;
    p.gap = (availW - targetCityW) / gaps;
    if (p.gap > 24) p.gap = 24;
    if (p.gap < 12) p.gap = 12;

    // Right-to-left chain, so dropping a group closes the row up instead of
    // leaving a hole where that stat used to sit.
    int statX = wx + w - 6;
    p.x[3] = statX - (sunsetIconW + 12 + sunsetW);
    if (showSunset) statX = p.x[3] - p.gap;
    p.x[2] = statX - (windIconW + 12 + windW);
    if (showWind) statX = p.x[2] - p.gap;
    p.x[1] = statX - (humIconW + 12 + humW);
    p.x[0] = p.x[1] - p.gap - (tempIconW + 12 + tempW);

    p.fits = (p.x[0] >= wx + 24);  // temperature group clears the weather icon
    return p;
  }

  int left = wx + 20, right = wx + w - 6;
  int targetCityW = (cityW > 130) ? 130 : cityW;
  int r = 0, next;
  int x = wx + 28 + targetCityW + 6;  // row 0 begins after the city line + gap
  p.x[0] = weatherPlace(x, tempIconW + 12 + tempW, &r, rows, left, right, p.gap, &next);
  p.row[0] = r; x = next;
  p.x[1] = weatherPlace(x, humIconW + 12 + humW, &r, rows, left, right, p.gap, &next);
  p.row[1] = r; x = next;
  if (showWind) {
    p.x[2] = weatherPlace(x, windIconW + 12 + windW, &r, rows, left, right, p.gap, &next);
    p.row[2] = r; x = next;
  }
  if (showSunset) {
    p.x[3] = weatherPlace(x, sunsetIconW + 12 + sunsetW, &r, rows, left, right, p.gap, &next);
    p.row[3] = r; x = next;
  }
  p.used = r + 1;
  p.fits = (x - p.gap <= right);  // the last group ends inside the card
  return p;
}

// ----------------------------------------------------------------------------
// Widget-mode element plumbing (phase 2)
//
// Per-element renderers extracted from updateBigDisplay() so the classic frame
// and the (upcoming) widget pass draw the same readouts from the same cached
// state. ElemCtx carries what used to be frame locals: anchors, visibility,
// the forceDraw/layoutReset frame flags and the erase colour (widget cells
// pass their own background instead of screen black). Debug boxes and ghost
// digits are suppressed when inWidget is set.
// ----------------------------------------------------------------------------

struct ElemCtx {
  unsigned long now;      // millis() stamp for this frame
  bool forceDraw;         // full repaint requested (boot / layout change)
  bool layoutReset;       // measured digit-cell caches invalid this frame
  bool inWidget;          // drawing inside a widget cell: no debug boxes/ghosts
  uint16_t bg;            // fill colour for every erase (TFT_BLACK in classic)
  int cx, cy;             // element anchor (classic OFFSET_*, widget cell centre)
  int cx2, cy2;           // second anchor: the clock row renders date from these
  int align;              // applyAlign mode (the widget pass centers)
  bool show, show2;       // visibility (classic SHOW_ELEMENT_* cfg; widgets true)
};

// Frame state shared between the classic pass and the renderers.
static unsigned long g_tFrame0 = 0;  // IN_BAND_BUDGET reference point
static unsigned long tSprMs = 0;     // speed sprite cost, classic slow-frame log
static bool componentUpdated = false;
static bool weatherPaintedFrame = false;
static int lastHour = -1, lastMin = -1, lastDay = -1, lastSpeed = -1,
           lastSat = -1, lastTimeStartX = -1, lastTimeWidth = -1,
           lastTimeY = -1, lastDateStartX = -1, lastDateWidth = -1,
           lastDateY = -1, lastSpeedSourceState = -1;
static double lastDispOdo = -1.0;
static TimerState lastState = READY;
static bool firstRun = true;
static int ds15_fontH = 0;

// Sidebar bar ease/hysteresis state (updateSidebarEase writes, renderers read).
static constexpr unsigned long SIDEBAR_EASE_MS = 400;
static constexpr int SIDEBAR_TEMP_DEADBAND_C = 2;
static int lastFuelPct = -1;
static int lastEngineTemp = -999;
static int lastTempValW = 0;
static TextRunCache tempRun = {}, fuelRun = {};
static float animTempFill = 0.0f;
static float animFuelFill = 0.0f;
static int lastTempFillH = 0;
static int lastFuelFillH = 0;
static float easeTempFrom = 0.0f, easeTempTo = 0.0f;
static float easeFuelFrom = 0.0f, easeFuelTo = 0.0f;
static unsigned long easeTempStart = 0, easeFuelStart = 0;

// Bottom-row shared state: sat/timer/battery display samples plus the shared
// width/height measurements and erase-on-move boxes the sidebar renderers
// use through their place*Col() helpers.
static int displaySat = 0;
static float displayBat = 0.0f;
static float tmrShown = 0.0f;
static unsigned long lastTmrShownAt = 0;
static float displayTmr = 0.0f;
static TimerState displayAccelState = READY;
static int w_sat_max = 0, w_bat_max = 0, w_badge_max = 0, w_tmr_max = 0;
static uint16_t h_sat_max = 0, h_bat_max = 0, h_tmr_max = 0,
                h_badge_max = 0, w_bat_num_max = 0;
static bool bottomRowLayoutInit = false;
static int lastSatX = -1, lastSatY = -1;
static int lastTmrX = -1, lastTmrY = -1;
static int lastBatX = -1, lastBatY = -1;
static int sb_satX = 0, sb_satY = 0;
static int sb_badgeX = 0, sb_tmrX = 0, sb_tmrY = 0, sb_tmrTotalW = 0;
static int sb_batX = 0, sb_batY = 0;

// Sidebar easing curve (file scope: used by the ease state machine).
static float easeOutCubic(float t) {
  float inv = 1.0f - t;
  return 1.0f - inv * inv * inv;
}

// Measure the DS-DIGIT_28px glyph tables once (this loads the font the
// 28px readouts need). Shared by the classic pass and the widget pass.
static void ensureDs15Metrics() {
  if (!ds15Measured) {
    ds15Measured = true;
    int16_t bx1, by1;
    uint16_t bw, bh;
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    char buf[2] = "0";
    for (int i = 0; i < 10; i++) {
      buf[0] = '0' + i;
      display.getTextBounds(buf, 0, 0, &bx1, &by1, &bw, &bh);
      ds15_digitWidth[i] = bw;
      ds15_digitXOff[i] = bx1;
    }
    display.getTextBounds("0", 0, 0, &bx1, &ds15_refY1, &bw, &bh);
    display.getTextBounds(".", 0, 0, &bx1, &by1, &ds15_dotWidth, &bh);
    ds15_dotXOff = bx1;
    // Ink band of the glyphs this font can print in a readout, for the tight
    // per-cell erase boxes (getTextBounds only gives the advance/line box).
    measureDs15Ink(ds15InkTop, ds15InkBot);
  }
}

// Shared bottom-row measurement: called from the classic sidebar position
// (and the widget pass) every frame; re-measures only after a layout reset.
static void measureBottomRow(bool layoutReset) {
  if (layoutReset) bottomRowLayoutInit = false;
  if (!bottomRowLayoutInit) {
    bottomRowLayoutInit = true;
    int16_t bx1, by1;
    uint16_t bw, bh;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
    char satPat[8] = "88";
    display.getTextBounds(satPat, 0, 0, &bx1, &by1, &bw, &bh);
    w_sat_max = ((bw + 8) > 16) ? (bw + 8) : 16;
    h_sat_max = 16 + 2 + bh + 2;

    int batCells = clampCells(BAT_INT_DIGITS + 1 + BAT_DEC_DIGITS);
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    char batPat[MAX_CELLS + 1];
    for (int i = 0; i < batCells; i++) batPat[i] = (i == BAT_INT_DIGITS) ? '.' : '8';
    batPat[batCells] = 0;
    display.getTextBounds(batPat, 0, 0, &bx1, &by1, &bw, &bh);
    w_bat_num_max = bw;
    uint16_t w_v_unit, h_v_unit;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    display.getTextBounds(" V", 0, 0, &bx1, &by1, &w_v_unit, &h_v_unit);
    w_bat_max = 14 + w_bat_num_max + w_v_unit;
    h_bat_max = (bh > 18) ? bh : 18;
    if (h_v_unit > h_bat_max)
      h_bat_max = h_v_unit;
    uint16_t bw1, bh1;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
    display.getTextBounds(ACCEL_BADGE_LINE1, 0, 0, &bx1, &by1, &bw1,
                          &bh1);
    int iconSize = 16;
    w_badge_max = ((bw1 + 8) > iconSize) ? (bw1 + 8) : iconSize;
    h_badge_max = iconSize + 2 + bh1 + 2;
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");

    int tmrCells = clampCells(TMR_INT_DIGITS + 1 + TMR_DEC_DIGITS);
    char tmrPat[MAX_CELLS + 1];
    for (int i = 0; i < tmrCells; i++) tmrPat[i] = (i == TMR_INT_DIGITS) ? '.' : '8';
    tmrPat[tmrCells] = 0;
    display.getTextBounds(tmrPat, 0, 0, &bx1, &by1, &bw, &bh);
    uint16_t w_s_unit, h_s_unit;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    display.getTextBounds(" S", 0, 0, &bx1, &by1, &w_s_unit, &h_s_unit);
    w_tmr_max = bw + w_s_unit;
    h_tmr_max = (bh > h_s_unit) ? bh : h_s_unit;
  }
}

// Bottom-row display samples plus the 20 Hz accel-timer sampling the timer
// readout depends on (no drawing).
static void updateBottomRowState(const SensorSnapshot &displaySnap) {
  displaySat = displaySnap.satellites;
  displayBat = displaySnap.batteryVoltage;
  // The accel timer value is computed at full precision by the sensors;
  // the display only samples it every 0.05s (20Hz) so the digit area
  // redraws at 20Hz instead of every sensor tick (less flicker).
  {
    unsigned long tNow = millis();
    if (displaySnap.accelState != RUNNING || tNow - lastTmrShownAt >= 50) {
      tmrShown = displaySnap.accelResultTime;
      lastTmrShownAt = tNow;
    }
  }
  // Format-only cap: a timer value wider than TMR_INT_DIGITS would index
  // tmrCells[] below zero (issue #7).
  displayTmr = clampToCells(tmrShown, TMR_INT_DIGITS, TMR_DEC_DIGITS);
  displayAccelState = displaySnap.accelState;
}

// Sidebar bar ease/hysteresis state machine (no drawing).
static void updateSidebarEase(const SensorSnapshot &displaySnap, unsigned long now,
                              bool forceDraw) {
  int currentFuel = displaySnap.fuelPercentage;
  int currentTemp = (int)displaySnap.engineTemperature;

  float targetTempPct = 0.0f;
  {
    float tClamped = (float)constrain(currentTemp, TEMP_BAR_MIN, TEMP_BAR_MAX);
    float tRange = (float)(TEMP_BAR_MAX - TEMP_BAR_MIN);
    targetTempPct = (tRange > 0.0f) ? ((tClamped - (float)TEMP_BAR_MIN) / tRange) : 0.0f;
  }
  float targetFuelPct = constrain(currentFuel / 100.0f, 0.0f, 1.0f);
}

// Sidebar column placement + erase-on-move, owned by the sidebar renderers
// so the classic and widget passes share one source of truth. Each returns
// the column force-redraw flag (frame forceDraw, or the box just moved).
static bool placeSatCol(const ElemCtx &c) {
  int satX = applyAlign(BIG_CENTER_X + c.cx, w_sat_max, c.align);
  int satY = BIG_CENTER_Y + c.cy;
  bool forceUpd = c.forceDraw;
  if (lastSatX >= 0 && lastSatY >= 0 &&
      (lastSatX != satX || lastSatY != satY)) {
    display.fillRect(lastSatX - 1, lastSatY - 1, w_sat_max + 2, h_sat_max + 2,
                     c.bg);
    forceUpd = true;
  }
  lastSatX = satX;
  lastSatY = satY;
  sb_satX = satX;
  sb_satY = satY;
  return forceUpd;
}

static bool placeTmrCol(const ElemCtx &c) {
  int tmrTotalW = w_badge_max + 5 + w_tmr_max;
  int badgeX = applyAlign(BIG_CENTER_X + c.cx, tmrTotalW, c.align);
  int tmrY = BIG_CENTER_Y + c.cy;
  bool forceUpd = c.forceDraw;
  if (lastTmrX >= 0 && lastTmrY >= 0 &&
      (lastTmrX != badgeX || lastTmrY != tmrY)) {
    display.fillRect(lastTmrX - 1, lastTmrY - 2, tmrTotalW + 2,
                     ((h_badge_max > h_tmr_max) ? h_badge_max : h_tmr_max) + 3, c.bg);
    forceUpd = true;
  }
  lastTmrX = badgeX;
  lastTmrY = tmrY;
  sb_badgeX = badgeX;
  sb_tmrX = badgeX + w_badge_max + 5;
  sb_tmrY = tmrY;
  sb_tmrTotalW = tmrTotalW;
  return forceUpd;
}

static bool placeBatCol(const ElemCtx &c) {
  int batX = applyAlign(BIG_CENTER_X + c.cx, w_bat_max, c.align);
  int batY = BIG_CENTER_Y + c.cy;
  bool forceUpd = c.forceDraw;
  if (lastBatX >= 0 && lastBatY >= 0 &&
      (lastBatX != batX || lastBatY != batY)) {
    display.fillRect(lastBatX - 1, lastBatY - 1, w_bat_max + 2, h_bat_max + 3,
                     c.bg);
    forceUpd = true;
  }
  lastBatX = batX;
  lastBatY = batY;
  sb_batX = batX;
  sb_batY = batY;
  return forceUpd;
}

// ----------------------------------------------------------------------------
// Natural footprint recording (widget mode)
// ----------------------------------------------------------------------------
// Every element's exact visual bounds are already known at the point the
// classic pass draws its debug-bounds box, so the same rectangles are recorded
// for two readers: the starter-layout derivation packs widgets at real sizes,
// and layout.get reports natural sizes so the app can warn about cells that
// are too small. Measured even when the debug box itself is off. The widget
// pass must not record: a cell-clipped size says more about the cell than
// about the element.
static int16_t g_elemBox[WELEM_COUNT][4];  // x, y, w, h in panel px

static void noteFootprint(ElemCtx &c, WidgetElem e, int x, int y, int w, int h) {
  if (c.inWidget) return;
  g_elemBox[e][0] = (int16_t)x;
  g_elemBox[e][1] = (int16_t)y;
  g_elemBox[e][2] = (int16_t)w;
  g_elemBox[e][3] = (int16_t)h;
  layoutNoteNatural(e, (uint16_t)w, (uint16_t)h);
}

// ----------------------------------------------------------------------------
// Speed unit label ("km/h"): boot/forceDraw pass, exactly as the old inline block.
// ----------------------------------------------------------------------------
static void drawElemSpeedUnit(ElemCtx &c) {
  int16_t x1, y1;
  uint16_t w, h;
  if (firstRun || c.forceDraw) {
    firstRun = false;
    if (c.show) {
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
      display.setTextColor(TFT_WHITE);
      display.getTextBounds(speedUnitLabel(UNITS_IMPERIAL), 0, 0, &x1, &y1, &w, &h);
      int unitX = BIG_CENTER_X + c.cx,
          unitY = BIG_CENTER_Y + c.cy;
      display.setCursor(unitX - (w / 2) - x1, unitY - y1);
      display.print(speedUnitLabel(UNITS_IMPERIAL));
      noteFootprint(c, WELEM_SPEED_UNIT, unitX - (w / 2) - 2, unitY - 2, w + 4, h + 4);
      if (!c.inWidget) drawDebugBox(display, unitX - (w / 2) - 2, unitY - 2, w + 4, h + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Dashboard signature text: drawn inside the forceDraw pass only.
// ----------------------------------------------------------------------------
static void drawElemSignature(ElemCtx &c) {
  int16_t x1, y1;
  uint16_t w, h;
  if (c.forceDraw) {
    if (c.show) {
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
      display.setTextColor(display.color565(150, 150, 150), c.bg);
      display.getTextBounds(DASHBOARD_SIGNATURE, 0, 0, &x1, &y1, &w, &h);
      int sigX = BIG_CENTER_X + c.cx,
          sigY = BIG_CENTER_Y + c.cy;
      display.setCursor(sigX - (w / 2) - x1, sigY - y1);
      display.print(DASHBOARD_SIGNATURE);
      noteFootprint(c, WELEM_SIGNATURE, sigX - (w / 2) - 2, sigY - 2, w + 4, h + 4);
      if (!c.inWidget) drawDebugBox(display, sigX - (w / 2) - 2, sigY - 2, w + 4, h + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Speed-source badge (HAL / GPS / G+H). Anchors stay OFFSET_-style: drawBadge() adds BIG_CENTER itself.
// ----------------------------------------------------------------------------
static void drawElemSpeedSource(ElemCtx &c, const SensorSnapshot &displaySnap) {
  int currentSourceState = displaySnap.speedSourceMode;
  if (c.show &&
      (currentSourceState != lastSpeedSourceState || c.forceDraw)) {
    lastSpeedSourceState = currentSourceState;
    componentUpdated = true;
    const char *label = "HAL";
    uint16_t color = TFT_CYAN;
    if (currentSourceState == 1) {
      label = "GPS";
      color = TFT_YELLOW;
    } else if (currentSourceState == 2) {
      label = "G+H";
      color = TFT_GREEN;
    }
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
    // Measure the widest of the three source labels once so the badge keeps a
    // constant size no matter which source is active (HAL / GPS / G+H).
    static int srcBadgeW = 0, srcBadgeH = 0;
    if (srcBadgeW == 0) {
      const char *labels[3] = {"HAL", "GPS", "G+H"};
      int16_t bx, by;
      uint16_t bw, bh;
      srcBadgeW = 0;
      int maxBh = 0;
      for (int i = 0; i < 3; i++) {
        display.getTextBounds(labels[i], 0, 0, &bx, &by, &bw, &bh);
        if ((int)bw > srcBadgeW) srcBadgeW = bw;
        if ((int)bh > maxBh) maxBh = bh;
      }
      srcBadgeW += 16;
      // drawBadge() pads fixedW+6 x (text h + 8) +6 around the badge: the
      // recorded footprint mirrors that so derivation sees the same box the
      // debug overlay draws.
      srcBadgeH = maxBh + 14;
    }
    drawBadge(label, c.cx, c.cy, color, srcBadgeW, c.bg, !c.inWidget);
    noteFootprint(c, WELEM_SPEED_SOURCE, BIG_CENTER_X + c.cx - (srcBadgeW + 6) / 2,
                  BIG_CENTER_Y + c.cy - srcBadgeH / 2, srcBadgeW + 6, srcBadgeH);
  }
}

// ----------------------------------------------------------------------------
// Phone-link badge: 1 Hz state poll, blink while pairing, solid when linked.
// ----------------------------------------------------------------------------
static void drawElemBle(ElemCtx &c) {
  // Phone link indicator: 0 = radio idle, 1 = advertising (pairing), 2 = phone
  // connected. The link state is polled at 1 Hz because the BLE callbacks run on
  // the stack's own task and the display must not touch the GATT state directly.
  // The icon is off when idle, blinks while pairing, and holds steady when a
  // phone is linked - always white. The blink phase is derived from millis(), so
  // it animates at the frame cadence (<= DISPLAY_REFRESH_MS) without touching BLE.
  static constexpr unsigned long BLE_BLINK_HALF_MS = 500;
  static int lastBleState = -1;
  static int cachedBleState = -1;
  static unsigned long lastBlePoll = 0;
  static bool lastBleVisible = false;
  unsigned long bleNow = millis();
  if (cachedBleState < 0 || bleNow - lastBlePoll >= 1000) {
    lastBlePoll = bleNow;
    cachedBleState = btLinkState();
  }
  int currentBleState = (cachedBleState < 0) ? 0 : cachedBleState;

  // Off when idle, blinking while pairing, solid once a phone is linked.
  bool bleVisible = false;
  if (currentBleState == 1) {
    bleVisible = ((bleNow / BLE_BLINK_HALF_MS) % 2) == 0;
  } else if (currentBleState == 2) {
    bleVisible = true;
  }

  if (c.show &&
      (currentBleState != lastBleState || bleVisible != lastBleVisible || c.forceDraw)) {
    lastBleState = currentBleState;
    lastBleVisible = bleVisible;
    int bleX = BIG_CENTER_X + c.cx;
    int bleY = BIG_CENTER_Y + c.cy;
    display.fillRect(bleX, bleY - 3, 21, 18, c.bg);  // erase for every phase
    if (bleVisible) {
      // Linked shows the thickened rune; pairing the plain one.
      drawBleIcon(bleX, bleY, TFT_WHITE, currentBleState == 2);
    }
    noteFootprint(c, WELEM_BLE, bleX, bleY - 3, 21, 18);
    if (!c.inWidget) drawDebugBox(display, bleX, bleY - 3, 21, 18);
  }
}

// ----------------------------------------------------------------------------
// Clock + date row. One renderer: both halves share font metrics, the fixed digit slots and the erase-on-move boxes (cx/cy = time, cx2/cy2 = date).
// ----------------------------------------------------------------------------
static void drawElemClock(ElemCtx &c, const SensorSnapshot &displaySnap) {
  int16_t tx1, ty1;
  // The two halves are gated separately: the widget pass calls this renderer
  // once per cell (clock alone, date alone), and if the clock's call consumed
  // lastDay before the date's own call ran, the date would miss its
  // day-change redraw frame.
  bool timeChanged = displaySnap.localHour != lastHour ||
                     displaySnap.minute != lastMin;
  bool dayChanged = displaySnap.day != lastDay;
  bool timeDue = c.show && (timeChanged || c.forceDraw);
  bool dateDue = c.show2 && (dayChanged || c.forceDraw);
  if (timeDue || dateDue) {
    if (timeDue) {
      lastHour = displaySnap.localHour;
      lastMin = displaySnap.minute;
    }
    if (dateDue) lastDay = displaySnap.day;
    componentUpdated = true;
    char hourStr[4] = "--", minStr[4] = "--", dayStr[4] = "--",
         monthStr[4] = "--", yearStr[4] = "--";
    if (displaySnap.timeValid) {
      snprintf(hourStr, 4, "%02d", displaySnap.localHour);
      snprintf(minStr, 4, "%02d", displaySnap.minute);
    }
    if (displaySnap.dateValid) {
      snprintf(dayStr, 4, "%02d", displaySnap.day);
      snprintf(monthStr, 4, "%02d", displaySnap.month);
      snprintf(yearStr, 4, "%02d", displaySnap.year);
    }
    static uint16_t w_sep_t = 0, h_sep_t = 0, w_sep_d = 0, h_sep_d = 0;
    static int16_t tx1_sep_t = 0, tx1_sep_d = 0;
    static int16_t ty1_sep_t = 0, ty1_sep_d = 0;
    if (w_sep_t == 0) {
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
      display.getTextBounds(":", 0, 0, &tx1_sep_t, &ty1_sep_t, &w_sep_t, &h_sep_t);
      display.getTextBounds("/", 0, 0, &tx1_sep_d, &ty1_sep_d, &w_sep_d, &h_sep_d);
    }
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    uint16_t w_h, h_h;
    display.getTextBounds("88", 0, 0, &tx1, &ty1, &w_h, &h_h);
    int16_t digitTY1 = ty1;
    // Every digit gets a fixed 15px slot (DS-DIGIT xAdvance) and is
    // right-anchored inside it, so digits, ghosts and separators never shift
    // when values change ('1' is much narrower than '8' but fills the same
    // slot).
    const int dSlot = 15;
    // Every separator sits in a fixed 4px gap between the glyph edges of the
    // digit groups, so the spacing around ":" and "/" is even on both sides
    // and never shifts when the digits change.
    const int sepGap = 4;
    int timeW = 16 + 6 + (2 * dSlot - 2 + sepGap + w_sep_t + sepGap + 1) + (2 * dSlot - 2);
    int timeX = (BIG_CENTER_X + c.cx) - (timeW / 2);
    int timeY = BIG_CENTER_Y + c.cy;
    int tDigitsX = timeX + 22;
    int tColonX = tDigitsX + (2 * dSlot - 2) + sepGap - tx1_sep_t;
    int tMinX = tColonX + w_sep_t + sepGap + 1;

    int dateW = 16 + 6 + (2 * dSlot - 2 + sepGap + w_sep_d + sepGap + 1) * 2 + (2 * dSlot - 2);
    int dateX = (BIG_CENTER_X + c.cx2) - (dateW / 2);
    int dateY = BIG_CENTER_Y + c.cy2;
    int dDayX = dateX + 22;
    int dSep1X = dDayX + (2 * dSlot - 2) + sepGap - tx1_sep_d;
    int dMonthX = dSep1X + w_sep_d + sepGap + 1;
    int dSep2X = dMonthX + (2 * dSlot - 2) + sepGap - tx1_sep_d;
    int dYearX = dSep2X + w_sep_d + sepGap + 1;

    int timeClearOfsY = std::min(std::min((int)-18, (int)digitTY1), (int)ty1_sep_t) - 4;
    int timeClearH = std::max(std::max((int)-2, (int)digitTY1 + (int)h_h), (int)ty1_sep_t + (int)h_sep_t) - std::min(std::min((int)-18, (int)digitTY1), (int)ty1_sep_t) + 8;

    int dateClearOfsY = std::min(std::min((int)-18, (int)digitTY1), (int)ty1_sep_d) - 4;
    int dateClearH = std::max(std::max((int)-2, (int)digitTY1 + (int)h_h), (int)ty1_sep_d + (int)h_sep_d) - std::min(std::min((int)-18, (int)digitTY1), (int)ty1_sep_d) + 8;

    // Each half's erase-on-move bookkeeping belongs to the half's own call:
    // a date-only call must not retarget the time's caches (and vice versa).
    if (c.show) {
      if (lastTimeStartX >= 0 && lastTimeY >= 0 && lastTimeY != timeY) {
        display.fillRect(lastTimeStartX - 8, lastTimeY + timeClearOfsY, lastTimeWidth + 16,
                          timeClearH, c.bg);
      }
      lastTimeStartX = timeX;
      lastTimeWidth = timeW;
      lastTimeY = timeY;
    }

    if (c.show2) {
      if (lastDateStartX >= 0 && lastDateY >= 0 && lastDateY != dateY) {
        display.fillRect(lastDateStartX - 8, lastDateY + dateClearOfsY, lastDateWidth + 16,
                          dateClearH, c.bg);
      }
      lastDateStartX = dateX;
      lastDateWidth = dateW;
      lastDateY = dateY;
    }

    // One cache per two-digit group: a cell is repainted only when the digit in
    // it changes, so a minute tick touches the ones column alone.
    static CellRunCache hourRun = {}, minRun = {}, dayRun = {}, monthRun = {},
                        yearRun = {};
    static StaticTextCache colonRun = {}, sep1Run = {}, sep2Run = {};
    if (c.show) {
      drawClockIcon(timeX, timeY - 18, TFT_WHITE);
      display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
      drawDsPair(display, hourRun, hourStr, tDigitsX, timeY, c.forceDraw);
      drawDsPair(display, minRun, minStr, tMinX, timeY, c.forceDraw);
      noteFootprint(c, WELEM_CLOCK, timeX - 2, timeY + timeClearOfsY + 2, timeW + 12, timeClearH - 4);
      if (!c.inWidget) drawDebugBox(display, timeX - 2, timeY + timeClearOfsY + 2, timeW + 12, timeClearH - 4);
    }

    if (c.show2) {
      drawCalendarIcon(dateX, dateY - 18, TFT_WHITE);
      display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
      drawDsPair(display, dayRun, dayStr, dDayX, dateY, c.forceDraw);
      drawDsPair(display, monthRun, monthStr, dMonthX, dateY, c.forceDraw);
      drawDsPair(display, yearRun, yearStr, dYearX, dateY, c.forceDraw);
    }

    // Draw separators in Conthrax font (single switch). Static glyphs: painted
    // only when their position or colour changes.
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
    if (c.show)
      drawStaticText(display, colonRun, tColonX, timeY, ":", TFT_WHITE, c.forceDraw);
    if (c.show2) {
      drawStaticText(display, sep1Run, dSep1X, dateY, "/", TFT_WHITE, c.forceDraw);
      drawStaticText(display, sep2Run, dSep2X, dateY, "/", TFT_WHITE, c.forceDraw);
      noteFootprint(c, WELEM_DATE, dateX - 2, dateY + dateClearOfsY + 2, dateW + 4, dateClearH - 4);
      if (!c.inWidget) drawDebugBox(display, dateX - 2, dateY + dateClearOfsY + 2, dateW + 4, dateClearH - 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Big speed readout (sprite path + direct-panel fallback).
// ----------------------------------------------------------------------------
static void drawElemSpeed(ElemCtx &c, int currentSpeed) {
  static unsigned long lastSpeedUpdate = 0;
  if (c.show && ((currentSpeed != lastSpeed &&
      (REFRESH_SPEED_MS == 0 || c.now - lastSpeedUpdate >= (unsigned long)REFRESH_SPEED_MS)) || c.forceDraw)) {
    int speedNumX = BIG_CENTER_X + c.cx,
        speedNumY = BIG_CENTER_Y + c.cy;

    // Digit metrics are measured once per boot and cached; the sprite itself
    // is (re)built by ensureSpeedSprite() at a safe point in loop(), never
    // mid-frame, so a post-OTA rebuild can't stall this frame.
    ensureSpeedMetrics();
    int spdCount = spdCountCached;

    char speedStr[12];
    snprintf(speedStr, sizeof(speedStr), "%d", currentSpeed);
    int len = strlen(speedStr);
    int boxLeft = applyAlign(speedNumX, w_speed3_max, c.align);

    // The direct-panel fallback below can skip frames (throttle); only commit
    // the new speed once a draw actually happened so a skipped change still
    // gets painted on the next redraw opportunity.
    bool drew = false;
    if (spValid) {
      unsigned long tSpr0 = millis();
      sp.fillSprite(c.bg);
      if ((c.inWidget ? false : SHOW_GHOST_DIGITS)) {
        sp.setTextColor(ghost_color);
        for (int ci = 0; ci < spdCount; ci++) {
          int cx = spdCellR[ci] + 4 - digitXOff[8] - digitWidth[8];
          sp.setCursor(cx, 2 - refY1);
          sp.print('8');
        }
      }
      sp.setTextColor(TFT_WHITE);
      for (int i = cellSkip(spdCount, len); i < len; i++) {
        int d = digitIndex(speedStr[i]);
        if (d < 0) continue;  // never index the metric tables out of range
        int cellIdx = (spdCount - len) + i;
        int cx = spdCellR[cellIdx] + 4 - digitXOff[d] - digitWidth[d] + digitRightOff[d];
        sp.setCursor(cx, 2 - refY1);
        sp.print(speedStr[i]);
      }
      sp.pushSprite(&display, boxLeft - 6, speedNumY - 2);
      drew = true;
      tSprMs = millis() - tSpr0;
    } else {
      // Direct-panel fallback (no sprite: OTA check, mem-saver or allocation
      // failed). Reload the 120px VLW on the display if a mem release
      // invalidated it, and cap the redraw rate so the big per-glyph SPI cost
      // can't eat the whole frame budget at 60 FPS. During an OTA check the
      // VLW file must NOT be re-read from flash mid-frame, and the last drawn
      // digits stay on screen until the sprite is rebuilt.
      static unsigned long lastFallbackDraw = 0;
      bool canFallback =
          !otaMemReleaseRequested && (c.forceDraw || c.now - lastFallbackDraw >= 33);
      if (canFallback) {
        lastFallbackDraw = c.now;
if (!vlw120Ready) {
          // In mem-saver mode the 45KB VLW120 buffer must stay freed (that is
          // the whole point of the mode); reloading it here used to re-run the
          // allocation on a fragmented heap and crash (bad_alloc -> abort).
          // A VLW font load also allocates its glyph tables + the cached 120px
          // buffer, so pre-check the largest free block: if it can't fit, stay
          // in the (degraded, no-speed) fallback this frame instead of risking
          // the uncaught new -> bad_alloc -> abort. Rechecked every frame until
          // the heap recovers, so it self-heals.
          if (!memSaverActive && (unsigned long)ESP.getMaxAllocHeap() >= 48000UL) {
            display.loadVLWFont("/Fonts/DS-DIGIT_120px.vlw");
            vlw120Ready = isVLW120FontReady();
          }
        }
        if (vlw120Ready) {
          if ((c.inWidget ? false : SHOW_GHOST_DIGITS)) {
            display.setTextColor(ghost_color, c.bg);
            for (int ci = 0; ci < spdCount; ci++) {
              int cx = boxLeft + spdCellR[ci] - 2 - digitXOff[8] - digitWidth[8];
              display.setCursor(cx, speedNumY - refY1);
              display.print('8');
            }
          } else {
            // No ghosts: erase every cell with an invisible black '8' so a
            // narrow digit never leaves residue from a wider one.
            display.setTextColor(c.bg);
            for (int ci = 0; ci < spdCount; ci++) {
              int cx = boxLeft + spdCellR[ci] - 2 - digitXOff[8] - digitWidth[8];
              display.setCursor(cx, speedNumY - refY1);
              display.print('8');
            }
          }
          if ((c.inWidget ? false : SHOW_GHOST_DIGITS))
            display.setTextColor(TFT_WHITE);
          else
            display.setTextColor(TFT_WHITE, c.bg);
          for (int i = cellSkip(spdCount, len); i < len; i++) {
            int d = digitIndex(speedStr[i]);
            if (d < 0) continue;  // never index the metric tables out of range
            int cellIdx = (spdCount - len) + i;
            int cellRight = boxLeft + spdCellR[cellIdx];
            int cx = cellRight - 2 - digitXOff[d] - digitWidth[d] + digitRightOff[d];
            display.setCursor(cx, speedNumY - refY1);
            display.print(speedStr[i]);
          }
          drew = true;
        }
      }
    }
    if (drew) {
      lastSpeed = currentSpeed;
      lastSpeedUpdate = c.now;
      componentUpdated = true;
    }
    noteFootprint(c, WELEM_SPEED, boxLeft - 6, speedNumY - 2, w_speed3_max + 12, h_speed_max + 6);
    if (!c.inWidget) drawDebugBox(display, boxLeft - 6, speedNumY - 2, w_speed3_max + 12, h_speed_max + 6);
  }
}

// ----------------------------------------------------------------------------
// Engine-temp sidebar bar. c.cx/c.cy are the bar top-left (absolute, like the OFFSET_ vars they replace). Ease/hysteresis state lives in updateSidebarEase.
// ----------------------------------------------------------------------------
static void drawElemBarTemp(ElemCtx &c, const SensorSnapshot &displaySnap) {
  int currentTemp = (int)displaySnap.engineTemperature;
  int currentTempDisp = (UNITS_IMPERIAL
                             ? (int)(cToF(displaySnap.engineTemperature) + 0.5f)
                             : currentTemp);
  bool tempSigChanged = abs(currentTemp - lastEngineTemp) >= SIDEBAR_TEMP_DEADBAND_C;
  // Left Sidebar: Engine Temp
  bool tempMoving = (c.now - easeTempStart) < SIDEBAR_EASE_MS;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      ((tempSigChanged || tempMoving) || c.forceDraw)))) {
    if (tempSigChanged) lastEngineTemp = currentTemp;

    int barX = c.cx, barY = c.cy, barW = SIDEBAR_LEFT_BAR_WIDTH, barH = SIDEBAR_LEFT_BAR_HEIGHT;

    // Colour ramp with three fade points, cold to hot: flat c_temp_norm below
    // TEMP_WARN_LOW, norm->warn across LOW..YEL, warn->crit across YEL..RED, then
    // flat c_temp_crit up to TEMP_BAR_MAX (the bar ends are scale only). The stops
    // are blended in RGB565, so warn->crit walks yellow->orange->red on its own.
    // The old third marker (TEMP_WARN_GRN) was never stored in NVS, never exported
    // and never in the WebUI, and its branch swallowed the amber band below it -
    // it was a leftover, so it is gone (issue #29); TEMP_WARN_LOW is its
    // replacement, this time stored, backed up and editable.
    uint16_t tempColor = rampColor3(currentTemp,
                                    TEMP_WARN_LOW, c_temp_norm,
                                    TEMP_WARN_YEL, c_temp_warn,
                                    TEMP_WARN_RED, c_temp_crit);

    drawAARoundRect(display, barX - 2, barY - 2, barW + 4, barH + 4, 4, tempColor);

    int fillH = (int)(barH * animTempFill);
    if (fillH > barH)
      fillH = barH;
    if (fillH < lastTempFillH) {
      display.fillRect(barX, barY + barH - lastTempFillH, barW, lastTempFillH - fillH, c.bg);
    }
    lastTempFillH = fillH;
    if (fillH > 0) {
      fillAARoundRect(display, barX, barY + barH - fillH, barW, fillH, 0,
                      tempColor, c.bg, c.bg);
    }

    char tBuf[16];
    snprintf(tBuf, sizeof(tBuf), "%d", currentTempDisp);
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    int tempTextW = display.textWidth(tBuf);

    int numStartX = barX + barW + 6;

    char valBuf[20];
    snprintf(valBuf, sizeof(valBuf), "%d  %s", currentTempDisp,
             tempUnitLabel(UNITS_IMPERIAL));
    int valW = display.textWidth(valBuf);
    int unitW = valW - tempTextW;   // gap + "c"
    int pad = ((lastTempValW > tempTextW) ? lastTempValW : tempTextW) + unitW + 6;
    lastTempValW = tempTextW;
    // Per-character repaint of "NN  C": only the digits that changed (plus the
    // unit tail they shift, because the glyphs are proportional) are erased and
    // redrawn. The band is two rows taller than the glyphs so the degree circle
    // below sits inside it and a moving number cannot leave half of it behind.
    if (drawTextRun(display, tempRun, numStartX, barY + barH, ALIGN_LEFT,
                    valBuf, tempColor, -13, 13, c.forceDraw)) {
      // Degree circle centered in the 10 px gap between number and "c";
      // drawn last so nothing repaints over it.
      drawAACircle(display, numStartX + tempTextW + 5, barY + barH - 10, 2,
                   tempColor);
    }
    noteFootprint(c, WELEM_BAR_LEFT, barX - 2, barY - 2, barW + 4 + 6 + pad, barH + 4);
    if (!c.inWidget) drawDebugBox(display, barX - 2, barY - 2, barW + 4 + 6 + pad, barH + 4);
  }
}

// ----------------------------------------------------------------------------
// Fuel sidebar bar. Same ease state as the temp bar.
// ----------------------------------------------------------------------------
static void drawElemBarFuel(ElemCtx &c, const SensorSnapshot &displaySnap) {
  int currentFuel = displaySnap.fuelPercentage;
  // Right Sidebar: Fuel
  bool fuelMoving = (c.now - easeFuelStart) < SIDEBAR_EASE_MS;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      ((currentFuel != lastFuelPct || fuelMoving) || c.forceDraw)))) {
    lastFuelPct = currentFuel;

    int barX = c.cx, barY = c.cy, barW = SIDEBAR_RIGHT_BAR_WIDTH, barH = SIDEBAR_RIGHT_BAR_HEIGHT;

    uint16_t fuelColor;
    if (currentFuel >= 100) {
      fuelColor = c_fuel_norm;
    } else if (currentFuel >= FUEL_WARN_YEL) {
      float range = (float)(100 - FUEL_WARN_YEL);
      float t = (range > 0) ? (100 - currentFuel) / range : 1.0f;
      fuelColor = blendColorLinear(c_fuel_norm, c_fuel_warn, t);
    } else if (currentFuel >= FUEL_WARN_RED) {
      float range = (float)(FUEL_WARN_YEL - FUEL_WARN_RED);
      float t = (range > 0) ? (FUEL_WARN_YEL - currentFuel) / range : 1.0f;
      fuelColor = blendColorLinear(c_fuel_warn, c_fuel_crit, t);
    } else {
      fuelColor = c_fuel_crit;
    }

    drawAARoundRect(display, barX - 2, barY - 2, barW + 4, barH + 4, 4, fuelColor);

    int fillH = (int)(barH * animFuelFill);
    if (fillH > barH)
      fillH = barH;
    if (fillH < 0)
      fillH = 0;
    if (fillH < lastFuelFillH) {
      display.fillRect(barX, barY + barH - lastFuelFillH, barW, lastFuelFillH - fillH, c.bg);
    }
    lastFuelFillH = fillH;
    if (fillH > 0) {
      fillAARoundRect(display, barX, barY + barH - fillH, barW, fillH, 0,
                      fuelColor, c.bg, c.bg);
    }

    char fBuf[10];
    snprintf(fBuf, sizeof(fBuf), "%d%%", currentFuel);
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    // Per-character repaint of "NN%" (right-aligned at the bar): only the digits
    // that changed are erased and redrawn, inside the glyph band, so the bar
    // outline next to it and the rows above/below stay untouched.
    drawTextRun(display, fuelRun, barX - 5, barY + barH, ALIGN_RIGHT, fBuf,
                fuelColor, -11, 11, c.forceDraw);
    int fuelTxtW = display.textWidth(fBuf);
    noteFootprint(c, WELEM_BAR_RIGHT, barX - 5 - fuelTxtW - 2, barY - 2, barW + 9 + fuelTxtW, barH + 4);
    if (!c.inWidget) drawDebugBox(display, barX - 5 - fuelTxtW - 2, barY - 2, barW + 9 + fuelTxtW, barH + 4);
  }
}

// ----------------------------------------------------------------------------
// Satellite count. placeSatCol() owns the erase-on-move box and the column force-redraw flag.
// ----------------------------------------------------------------------------
static void drawElemSat(ElemCtx &c) {
  bool forceDrawSat = placeSatCol(c);
  // -- Satellite count (icon with the count rendered below in Conthrax 10px,
  // same compact style as the accel badge) --
  static int satIconX = -1, satIconY = -1; // where the icon currently is
  static TextRunCache satRun = {};         // last value printed under the icon
  bool satIconRedraw = (satIconX != sb_satX || satIconY != sb_satY);
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (displaySat != lastSat || forceDrawSat)))) {
    lastSat = displaySat;
    componentUpdated = true;
    // SAT_DIGITS is this readout's width, like every other *_DIGITS parameter
    // (issue #41): the value is capped to what that many digits can print - the
    // same issue #7 discipline every other readout uses - and the erase box is
    // sized from it. Until now the number was formatted at whatever width it
    // happened to need and the box was hardcoded to two digits ("44"), so the
    // WebUI control changed nothing.
    int satDigits = SAT_DIGITS;
    if (satDigits < 1) satDigits = 1;
    if (satDigits > 3) satDigits = 3;  // CFG_INT band is 1..3; defensive
    int satCeil = 1;
    for (int i = 0; i < satDigits; i++) satCeil *= 10;
    int satVal = displaySat > satCeil - 1 ? satCeil - 1 : displaySat;
    if (satVal < 0) satVal = 0;
    char satStr[8];
    snprintf(satStr, sizeof(satStr), "%d", satVal);
    int16_t bx1_s, by1_s;
    uint16_t bw1_s, bh1_s;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
    display.getTextBounds(satStr, 0, 0, &bx1_s, &by1_s, &bw1_s, &bh1_s);
    int iconX = sb_satX + (w_sat_max - 16) / 2;
    int drawY = sb_satY + 19 - by1_s;
    if (c.forceDraw || satIconRedraw) {
      // The icon is static; repaint it only when first drawn or when its
      // position changes (full-screen redraws / layout changes).
      display.fillRect(sb_satX - 1, sb_satY - 1, w_sat_max + 2, h_sat_max + 2,
                        c.bg);
      drawSatelliteIcon(iconX, sb_satY + 1, TFT_WHITE);
      satIconX = sb_satX;
      satIconY = sb_satY;
    }
    // Per-character: only the digits that changed are erased and repainted, each
    // erase box sized to the text band (by1_s is -baseline, bh1_s the line box),
    // so the satellite icon above and the rows below are never touched.
    drawTextRun(display, satRun, sb_satX + w_sat_max / 2, drawY, ALIGN_CENTER,
                satStr, TFT_WHITE, by1_s - 1, (int)bh1_s + 2,
                c.forceDraw || satIconRedraw);
    noteFootprint(c, WELEM_SAT, sb_satX - 1, sb_satY - 1, w_sat_max + 2, h_sat_max + 2);
    if (!c.inWidget) drawDebugBox(display, sb_satX - 1, sb_satY - 1, w_sat_max + 2, h_sat_max + 2);
  }
}

// ----------------------------------------------------------------------------
// Accel status badge. placeTmrCol() owns the column erase-on-move (shared with the timer).
// ----------------------------------------------------------------------------
static void drawElemAccel(ElemCtx &c) {
  bool forceDrawTmr = placeTmrCol(c);
  // -- Accel badge --
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (displayAccelState != lastState || forceDrawTmr)))) {
    lastState = displayAccelState;
    componentUpdated = true;
    uint16_t timerColor =
        (displayAccelState == RUNNING)
            ? TFT_YELLOW
            : ((displayAccelState == FINISHED) ? TFT_GREEN : TFT_WHITE);
    int16_t bx1_b, by1_b;
    uint16_t bw1_b, bh1_b;
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
    display.getTextBounds(ACCEL_BADGE_LINE1, 0, 0, &bx1_b, &by1_b,
                          &bw1_b, &bh1_b);
    int iconX = sb_badgeX + (w_badge_max - 16) / 2;
    display.setTextColor(timerColor, c.bg);
    display.setCursor(sb_badgeX + (w_badge_max - bw1_b) / 2 - bx1_b,
                      sb_tmrY + 19 - by1_b);
    display.print(ACCEL_BADGE_LINE1);
    drawStopwatchIcon(iconX, sb_tmrY + 1, timerColor);
  }
}

// ----------------------------------------------------------------------------
// Accel timer readout (placeTmrCol again is idempotent with the accel renderer).
// ----------------------------------------------------------------------------
static void drawElemTmr(ElemCtx &c) {
  bool forceDrawTmr = placeTmrCol(c);  // idempotent with the accel renderer
  // -- Timer --
  static int tmrCells[MAX_CELLS] = {0};
  static int tmrCellW = 0, tmrCellsCount = 0;
  static CellRunCache tmrRun = {};
  static StaticTextCache tmrUnitTxt = {};
  if (c.layoutReset) tmrCellsCount = 0;
  if (tmrCellsCount == 0) {
    tmrCellsCount = clampCells(TMR_INT_DIGITS + 1 + TMR_DEC_DIGITS);
    measureDs15Cells(tmrCells, tmrCellW, tmrCellsCount, TMR_INT_DIGITS);
  }
  char tmrStr[12];
  snprintf(tmrStr, sizeof(tmrStr), "%.*f", TMR_DEC_DIGITS, displayTmr);
  static char lastTmrStr[12] = "";
  static TimerState lastStateTimer = READY;
  bool tmrChanged = strcmp(tmrStr, lastTmrStr) != 0 || displayAccelState != lastStateTimer;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (tmrChanged || forceDrawTmr)))) {
    strcpy(lastTmrStr, tmrStr);
    lastStateTimer = displayAccelState;
    componentUpdated = true;
    uint16_t timerColor =
        (displayAccelState == RUNNING)
            ? TFT_YELLOW
            : ((displayAccelState == FINISHED) ? TFT_GREEN : TFT_WHITE);
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    drawDsCells(display, tmrRun, tmrCells, tmrCellsCount, sb_tmrX,
                sb_tmrY - ds15_refY1, tmrStr, timerColor, TMR_INT_DIGITS,
                (c.inWidget ? false : SHOW_GHOST_DIGITS), ghost_color, c.forceDraw);
    // Static " S" unit: repaints only on a full redraw or when the grid moves.
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    int sRight = sb_tmrX + tmrCells[tmrCellsCount - 1];
    drawStaticText(display, tmrUnitTxt, sRight - 2, sb_tmrY - ds15_refY1, " S",
                   timerColor, c.forceDraw);
    noteFootprint(c, WELEM_TMR, sb_badgeX - 1, sb_tmrY - 2, sb_tmrTotalW + 2, ((h_badge_max > h_tmr_max) ? h_badge_max : h_tmr_max) + 3);
    if (!c.inWidget) drawDebugBox(display, sb_badgeX - 1, sb_tmrY - 2, sb_tmrTotalW + 2, ((h_badge_max > h_tmr_max) ? h_badge_max : h_tmr_max) + 3);
  }
}

// ----------------------------------------------------------------------------
// Battery readout. placeBatCol() owns the erase-on-move box.
// ----------------------------------------------------------------------------
static void drawElemBat(ElemCtx &c) {
  bool forceDrawBat = placeBatCol(c);
  int batX = sb_batX, batY = sb_batY;
  // -- Battery voltage --
  static int batCells[MAX_CELLS] = {0};
  static int batCellW = 0, batCellsCount = 0;
  static CellRunCache batRun = {};
  static StaticTextCache batUnitTxt = {};
  static BatteryIconCache batIcon = {};
  if (c.layoutReset) batCellsCount = 0;
  if (batCellsCount == 0) {
    batCellsCount = clampCells(BAT_INT_DIGITS + 1 + BAT_DEC_DIGITS);
    measureDs15Cells(batCells, batCellW, batCellsCount, BAT_INT_DIGITS);
  }
  char batStr[12];
  // Format-only cap: displayBat itself must keep its real value for the colour
  // and icon thresholds below (issue #7).
  snprintf(batStr, sizeof(batStr), "%.*f", BAT_DEC_DIGITS,
           clampToCells(displayBat, BAT_INT_DIGITS, BAT_DEC_DIGITS));
  static char lastBatStr[12] = "";
  static unsigned long lastBatUpdate = 0;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      ((strcmp(batStr, lastBatStr) != 0 && (REFRESH_BAT_MS == 0 || c.now - lastBatUpdate >= (unsigned long)REFRESH_BAT_MS)) || forceDrawBat)))) {
    lastBatUpdate = c.now;
    strcpy(lastBatStr, batStr);
    componentUpdated = true;
    uint16_t batColor = TFT_YELLOW;
    if (displayBat > 0.5f && displayBat < 11.8f)
      batColor = TFT_RED;
    else if (displayBat >= 13.1f)
      batColor = TFT_GREEN;
    else if (displayBat <= 0.5f)
      batColor = TFT_WHITE;
    int batClearTop = batY + ds15_refY1 - 3;
    int batClearH = h_bat_max + 6;
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    drawDsCells(display, batRun, batCells, batCellsCount, batX + 14, batY,
                batStr, batColor, BAT_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS),
                ghost_color, c.forceDraw);
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    int batRight = (batX + 14) + batCells[batCellsCount - 1];
    drawStaticText(display, batUnitTxt, batRight - 2, batY, " V", batColor,
                   c.forceDraw);
    int iconCY = batY + ds15_refY1 + (h_bat_max / 2);
    drawBatteryIconCached(batIcon, batX, batteryIconTop(iconCY), displayBat,
                          batColor, c.forceDraw);
    noteFootprint(c, WELEM_BAT, batX, batClearTop, w_bat_max, batClearH);
    if (!c.inWidget) drawDebugBox(display, batX, batClearTop, w_bat_max, batClearH);
  }
}

// ----------------------------------------------------------------------------
// Instant fuel-economy readout with IST badge.
// ----------------------------------------------------------------------------
static void drawElemInstKml(ElemCtx &c, const SensorSnapshot &displaySnap) {
  // --- Instant KM/L ---
  float displayInstKml = displaySnap.instantKml;
  if (UNITS_IMPERIAL) displayInstKml = kmlToMpg(displaySnap.instantKml);
  // Clamp in both unit modes: imperial economy can exceed the cells (45 km/L =
  // 105.8 MPG) and so can a metric value with few INST_INT_DIGITS - either
  // formats wider than instCells[] and drives the index negative (#7).
  displayInstKml = clampToCells(displayInstKml, INST_INT_DIGITS, INST_DEC_DIGITS);
  static float lastDispInstKml = -1.0f;
  static unsigned long lastInstUpdate = 0;
  bool instChanged = fabsf(displayInstKml - lastDispInstKml) >= 0.1f;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      ((instChanged && (REFRESH_INST_MS == 0 || c.now - lastInstUpdate >= (unsigned long)REFRESH_INST_MS)) || c.forceDraw)))) {
    lastInstUpdate = c.now;
    lastDispInstKml = displayInstKml;
    componentUpdated = true;

    int instCenterX = BIG_CENTER_X + c.cx;
    int instY = BIG_CENTER_Y + c.cy;

    static uint16_t badgeW_ist = 0, badgeH_ist = 0;
    static int16_t badgeBx_ist = 0, badgeBy_ist = 0;
    static uint16_t w_kml_unit = 0;
    static int instLayoutMode = -1;
    int instMode = UNITS_IMPERIAL ? 1 : 0;
    if (instLayoutMode != instMode) {
      instLayoutMode = instMode;
      int16_t tl1, tl2;
      uint16_t th1, bw, bh;
      display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
      display.getTextBounds("88.8", 0, 0, &tl1, &tl2, &bw, &th1);
      ds15_fontH = th1;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.getTextBounds(economyUnitLabel(UNITS_IMPERIAL), 0, 0, &tl1, &tl2, &w_kml_unit, &th1);
      display.getTextBounds("IST", 0, 0, &badgeBx_ist, &badgeBy_ist, &bw, &bh);
      badgeW_ist = bw + 6;
      badgeH_ist = bh + 4;
    }
    static int instCells[MAX_CELLS] = {0};
    static int instCellW = 0, instCellsCount = 0;
    static CellRunCache instRun = {};
    if (c.layoutReset) instCellsCount = 0;
    if (instCellsCount == 0) {
      instCellsCount = clampCells(INST_INT_DIGITS + 1 + INST_DEC_DIGITS);
      measureDs15Cells(instCells, instCellW, instCellsCount, INST_INT_DIGITS);
    }

    char instStr[12];
    if (displayInstKml > 0.0f)
      snprintf(instStr, sizeof(instStr), "%.*f", INST_DEC_DIGITS, displayInstKml);
    else
      snprintf(instStr, sizeof(instStr), "0.0");

    uint16_t w_right_ist = (badgeW_ist > w_kml_unit) ? badgeW_ist : w_kml_unit;
    int currentInstWidth = instCellW + 4 + w_right_ist;
    int instNumAreaX = applyAlign(instCenterX, currentInstWidth, c.align);

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell repaint. The static badge/unit column to the right is never
    // touched: each erase box stops at the cell's right edge.
    drawDsCells(display, instRun, instCells, instCellsCount, instNumAreaX, instY,
                instStr, TFT_CYAN, INST_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS),
                ghost_color, c.forceDraw);

    // Static badge + unit: drawn once (boot / layout change), never on value
    // updates.
    if (c.forceDraw) {
      int rightColInstX = instNumAreaX + instCellW + 4;
      int instBadgeX = rightColInstX + (w_right_ist - badgeW_ist) / 2;
      int instBadgeY = instY - 18;
      drawAARoundRect(display, instBadgeX, instBadgeY, badgeW_ist, badgeH_ist, 2,
                      TFT_CYAN);
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_CYAN);
      display.setCursor(instBadgeX + 3 - badgeBx_ist,
                        instBadgeY - badgeBy_ist + 2);
      display.print("IST");

      int kmlInstX = rightColInstX + (w_right_ist - w_kml_unit) / 2;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_CYAN);
      display.setCursor(kmlInstX, instY - 1);
      display.print(economyUnitLabel(UNITS_IMPERIAL));
    }

    if (!c.inWidget) {
      int instTop = instY + std::min((int)ds15_refY1, -18);
      int instBottom = instY + (int)ds15_refY1 + (int)ds15_fontH;
      noteFootprint(c, WELEM_INST_KML, instNumAreaX - 2, instTop - 2, currentInstWidth + 4,
                    instBottom - instTop + 4);
      if (SHOW_ELEMENT_BOUNDS)
        drawDebugBox(display, instNumAreaX - 2, instTop - 2, currentInstWidth + 4,
                     instBottom - instTop + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Average fuel-economy readout with AVG badge.
// ----------------------------------------------------------------------------
static void drawElemAvgKml(ElemCtx &c, const SensorSnapshot &displaySnap) {
  // --- Average KM/L ---
  float displayAvgKml = displaySnap.averageKml;
  if (UNITS_IMPERIAL) displayAvgKml = kmlToMpg(displaySnap.averageKml);
  // Clamp in both unit modes so the string never outgrows avgCells[] (#7).
  displayAvgKml = clampToCells(displayAvgKml, AVG_INT_DIGITS, AVG_DEC_DIGITS);
  static float lastDispAvgKml = -1.0f;
  bool avgChanged = fabsf(displayAvgKml - lastDispAvgKml) >= 0.1f;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (avgChanged || c.forceDraw)))) {
    lastDispAvgKml = displayAvgKml;
    componentUpdated = true;

    int avgCenterX = BIG_CENTER_X + c.cx;
    int avgY = BIG_CENTER_Y + c.cy;

    static uint16_t badgeW_avg = 0, badgeH_avg = 0;
    static int16_t badgeBx_avg = 0, badgeBy_avg = 0;
    static uint16_t w_kml_unit_avg = 0;
    static int avgLayoutMode = -1;
    int avgMode = UNITS_IMPERIAL ? 1 : 0;
    if (avgLayoutMode != avgMode) {
      avgLayoutMode = avgMode;
      uint16_t bw, bh;
      int16_t tl1, tl2;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.getTextBounds(economyUnitLabel(UNITS_IMPERIAL), 0, 0, &tl1, &tl2, &w_kml_unit_avg, &bh);
      display.getTextBounds("AVG", 0, 0, &badgeBx_avg, &badgeBy_avg, &bw, &bh);
      badgeW_avg = bw + 6;
      badgeH_avg = bh + 4;
    }
    static int avgCells[MAX_CELLS] = {0};
    static int avgCellW = 0, avgCellsCount = 0;
    static CellRunCache avgRun = {};
    if (c.layoutReset) avgCellsCount = 0;
    if (avgCellsCount == 0) {
      avgCellsCount = clampCells(AVG_INT_DIGITS + 1 + AVG_DEC_DIGITS);
      measureDs15Cells(avgCells, avgCellW, avgCellsCount, AVG_INT_DIGITS);
    }

    char avgStr[12];
    if (displayAvgKml > 0.0f)
      snprintf(avgStr, sizeof(avgStr), "%.*f", AVG_DEC_DIGITS, displayAvgKml);
    else
      snprintf(avgStr, sizeof(avgStr), "0.0");

    uint16_t w_right_avg = (badgeW_avg > w_kml_unit_avg) ? badgeW_avg : w_kml_unit_avg;
    int currentAvgWidth = avgCellW + 4 + w_right_avg;
    int avgNumAreaX = applyAlign(avgCenterX, currentAvgWidth, c.align);

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell repaint; the static badge/unit column to the right is never
    // covered, every erase box stops at its own cell's right edge.
    drawDsCells(display, avgRun, avgCells, avgCellsCount, avgNumAreaX, avgY,
                avgStr, TFT_YELLOW, AVG_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS),
                ghost_color, c.forceDraw);

    // Static badge + unit: drawn once (boot / layout change), never on value
    // updates.
    if (c.forceDraw) {
      int rightColAvgX = avgNumAreaX + avgCellW + 4;
      int avgBadgeX = rightColAvgX + (w_right_avg - badgeW_avg) / 2;
      int avgBadgeY = avgY - 18;
      drawAARoundRect(display, avgBadgeX, avgBadgeY, badgeW_avg, badgeH_avg, 2,
                      TFT_YELLOW);
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_YELLOW);
      display.setCursor(avgBadgeX + 3 - badgeBx_avg, avgBadgeY - badgeBy_avg + 2);
      display.print("AVG");

      int kmlAvgX = rightColAvgX + (w_right_avg - w_kml_unit_avg) / 2;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_YELLOW);
      display.setCursor(kmlAvgX, avgY - 1);
      display.print(economyUnitLabel(UNITS_IMPERIAL));
    }

    if (!c.inWidget) {
      int avgTop = avgY + std::min((int)ds15_refY1, -18);
      int avgBottom = avgY + (int)ds15_refY1 + (int)ds15_fontH;
      noteFootprint(c, WELEM_AVG_KML, avgNumAreaX - 2, avgTop - 2, currentAvgWidth + 4,
                    avgBottom - avgTop + 4);
      if (SHOW_ELEMENT_BOUNDS)
        drawDebugBox(display, avgNumAreaX - 2, avgTop - 2, currentAvgWidth + 4,
                     avgBottom - avgTop + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Average-speed readout with AVG badge.
// ----------------------------------------------------------------------------
static void drawElemAvgSpeed(ElemCtx &c, const SensorSnapshot &displaySnap) {
  // --- Average Speed (3 int digits, no decimal) ---
  float displayAvgSpd = displaySnap.averageSpeed;
  if (UNITS_IMPERIAL) displayAvgSpd = kmhToMph(displaySnap.averageSpeed);
  displayAvgSpd = clampToCells(displayAvgSpd, AVG_SPEED_INT_DIGITS, AVG_SPEED_DEC_DIGITS);
  static float lastDispAvgSpd = -1.0f;
  bool avgSpdChanged = fabsf(displayAvgSpd - lastDispAvgSpd) >= 1.0f;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (avgSpdChanged || c.forceDraw)))) {
    lastDispAvgSpd = displayAvgSpd;
    componentUpdated = true;

    int avgSpdCenterX = BIG_CENTER_X + c.cx;
    int avgSpdY = BIG_CENTER_Y + c.cy;

    static uint16_t w_kmh_unit = 0;
    static uint16_t badgeW_avgSpd = 0, badgeH_avgSpd = 0;
    static int16_t badgeBx_avgSpd = 0, badgeBy_avgSpd = 0;
    static int avgSpdLayoutMode = -1;
    int avgSpdMode = UNITS_IMPERIAL ? 1 : 0;
    if (avgSpdLayoutMode != avgSpdMode) {
      avgSpdLayoutMode = avgSpdMode;
      uint16_t bw, bh;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.getTextBounds("AVG", 0, 0, &badgeBx_avgSpd, &badgeBy_avgSpd, &bw, &bh);
      badgeW_avgSpd = bw + 6;
      badgeH_avgSpd = bh + 4;
      display.getTextBounds(speedUnitLabel(UNITS_IMPERIAL), 0, 0, &badgeBx_avgSpd, &badgeBy_avgSpd, &w_kmh_unit, &bh);
    }
    static int avgSpdCells[MAX_CELLS] = {0};
    static int avgSpdCellW = 0, avgSpdCellsCount = 0;
    static CellRunCache avgSpdRun = {};
    if (c.layoutReset) avgSpdCellsCount = 0;
    if (avgSpdCellsCount == 0) {
      avgSpdCellsCount = clampCells(AVG_SPEED_INT_DIGITS + (AVG_SPEED_DEC_DIGITS > 0 ? 1 + AVG_SPEED_DEC_DIGITS : 0));
      measureDs15Cells(avgSpdCells, avgSpdCellW, avgSpdCellsCount, AVG_SPEED_DEC_DIGITS > 0 ? AVG_SPEED_INT_DIGITS : -1);
    }

    char avgSpdStr[12];
    if (displayAvgSpd > 0.0f) {
      if (AVG_SPEED_DEC_DIGITS > 0)
        snprintf(avgSpdStr, sizeof(avgSpdStr), "%.*f", AVG_SPEED_DEC_DIGITS, displayAvgSpd);
      else
        snprintf(avgSpdStr, sizeof(avgSpdStr), "%d", (int)displayAvgSpd);
    } else {
      snprintf(avgSpdStr, sizeof(avgSpdStr), "0");
    }

    uint16_t w_right_avgSpd = (badgeW_avgSpd > w_kmh_unit) ? badgeW_avgSpd : w_kmh_unit;
    int currentAvgSpdWidth = avgSpdCellW + 4 + w_right_avgSpd;
    int avgSpdNumAreaX = applyAlign(avgSpdCenterX, currentAvgSpdWidth, c.align);

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell repaint; the static badge/unit column to the right is never
    // covered, every erase box stops at its own cell's right edge.
    drawDsCells(display, avgSpdRun, avgSpdCells, avgSpdCellsCount,
                avgSpdNumAreaX, avgSpdY, avgSpdStr, TFT_YELLOW,
                AVG_SPEED_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS), ghost_color, c.forceDraw,
                AVG_SPEED_DEC_DIGITS > 0 ? AVG_SPEED_INT_DIGITS : -1);

    // Static badge + unit: drawn once (boot / layout change), never on value
    // updates.
    if (c.forceDraw) {
      int rightColAvgSpdX = avgSpdNumAreaX + avgSpdCellW + 4;
      int avgSpdBadgeX = rightColAvgSpdX + (w_right_avgSpd - badgeW_avgSpd) / 2;
      int avgSpdBadgeY = avgSpdY - 18;
      drawAARoundRect(display, avgSpdBadgeX, avgSpdBadgeY, badgeW_avgSpd, badgeH_avgSpd, 2, TFT_YELLOW);
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_YELLOW);
      display.setCursor(avgSpdBadgeX + 3 - badgeBx_avgSpd, avgSpdBadgeY - badgeBy_avgSpd + 2);
      display.print("AVG");

      int kmhAvgX = rightColAvgSpdX + (w_right_avgSpd - w_kmh_unit) / 2;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_YELLOW);
      display.setCursor(kmhAvgX, avgSpdY - 1);
      display.print(speedUnitLabel(UNITS_IMPERIAL));
    }

    if (!c.inWidget) {
      int avgSpdTop = avgSpdY + std::min((int)ds15_refY1, -18);
      int avgSpdBottom = avgSpdY + (int)ds15_refY1 + (int)ds15_fontH;
      noteFootprint(c, WELEM_AVG_SPEED, avgSpdNumAreaX - 2, avgSpdTop - 2,
                    currentAvgSpdWidth + 4, avgSpdBottom - avgSpdTop + 4);
      if (SHOW_ELEMENT_BOUNDS)
        drawDebugBox(display, avgSpdNumAreaX - 2, avgSpdTop - 2,
                     currentAvgSpdWidth + 4, avgSpdBottom - avgSpdTop + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Session max-speed readout with MAX badge.
// ----------------------------------------------------------------------------
static void drawElemMaxSpeed(ElemCtx &c, const SensorSnapshot &displaySnap) {
  // --- Max Speed (session peak, RAM-only; resets on reboot) ---
  float displayMaxSpd = displaySnap.maxSpeed;
  if (UNITS_IMPERIAL) displayMaxSpd = kmhToMph(displaySnap.maxSpeed);
  // Clamp so a converted value can never overflow the fixed cell count.
  displayMaxSpd = clampToCells(displayMaxSpd, MAX_SPEED_INT_DIGITS, MAX_SPEED_DEC_DIGITS);
  static float lastDispMaxSpd = -1.0f;
  bool maxSpdChanged = fabsf(displayMaxSpd - lastDispMaxSpd) >= 1.0f;
  // ds15_fontH is normally set by the Instant KM/L block below; if that element
  // is hidden (and we are the first visible 28px consumer), self-measure so the
  // clear height / debug box stay correct.
  if (ds15_fontH == 0) {
    int16_t msfx, msfy;
    uint16_t msfw, msfh;
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    display.getTextBounds("88", 0, 0, &msfx, &msfy, &msfw, &msfh);
    ds15_fontH = msfh;
  }
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      (maxSpdChanged || c.forceDraw)))) {
    lastDispMaxSpd = displayMaxSpd;
    componentUpdated = true;

    int maxSpdCenterX = BIG_CENTER_X + c.cx;
    int maxSpdY = BIG_CENTER_Y + c.cy;

    static uint16_t w_kmh_unit_maxSpd = 0;
    static uint16_t badgeW_maxSpd = 0, badgeH_maxSpd = 0;
    static int16_t badgeBx_maxSpd = 0, badgeBy_maxSpd = 0;
    static int maxSpdLayoutMode = -1;
    int maxSpdMode = UNITS_IMPERIAL ? 1 : 0;
    if (maxSpdLayoutMode != maxSpdMode) {
      maxSpdLayoutMode = maxSpdMode;
      uint16_t bw, bh;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.getTextBounds("MAX", 0, 0, &badgeBx_maxSpd, &badgeBy_maxSpd, &bw, &bh);
      badgeW_maxSpd = bw + 6;
      badgeH_maxSpd = bh + 4;
      display.getTextBounds(speedUnitLabel(UNITS_IMPERIAL), 0, 0, &badgeBx_maxSpd, &badgeBy_maxSpd, &w_kmh_unit_maxSpd, &bh);
    }
    static int maxSpdCells[MAX_CELLS] = {0};
    static int maxSpdCellW = 0, maxSpdCellsCount = 0;
    static CellRunCache maxSpdRun = {};
    if (c.layoutReset) maxSpdCellsCount = 0;
    if (maxSpdCellsCount == 0) {
      maxSpdCellsCount = clampCells(MAX_SPEED_INT_DIGITS + (MAX_SPEED_DEC_DIGITS > 0 ? 1 + MAX_SPEED_DEC_DIGITS : 0));
      measureDs15Cells(maxSpdCells, maxSpdCellW, maxSpdCellsCount, MAX_SPEED_DEC_DIGITS > 0 ? MAX_SPEED_INT_DIGITS : -1);
    }

    char maxSpdStr[12];
    if (displayMaxSpd > 0.0f) {
      if (MAX_SPEED_DEC_DIGITS > 0)
        snprintf(maxSpdStr, sizeof(maxSpdStr), "%.*f", MAX_SPEED_DEC_DIGITS, displayMaxSpd);
      else
        snprintf(maxSpdStr, sizeof(maxSpdStr), "%d", (int)displayMaxSpd);
    } else {
      snprintf(maxSpdStr, sizeof(maxSpdStr), "0");
    }

    uint16_t w_right_maxSpd = (badgeW_maxSpd > w_kmh_unit_maxSpd) ? badgeW_maxSpd : w_kmh_unit_maxSpd;
    int currentMaxSpdWidth = maxSpdCellW + 4 + w_right_maxSpd;
    int maxSpdNumAreaX = applyAlign(maxSpdCenterX, currentMaxSpdWidth, c.align);

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell repaint; the static badge/unit column to the right is never
    // covered, every erase box stops at its own cell's right edge.
    drawDsCells(display, maxSpdRun, maxSpdCells, maxSpdCellsCount,
                maxSpdNumAreaX, maxSpdY, maxSpdStr, TFT_MAGENTA,
                MAX_SPEED_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS), ghost_color, c.forceDraw,
                MAX_SPEED_DEC_DIGITS > 0 ? MAX_SPEED_INT_DIGITS : -1);

    // Static badge + unit: drawn once (boot / layout change), never on value
    // updates.
    if (c.forceDraw) {
      int rightColMaxSpdX = maxSpdNumAreaX + maxSpdCellW + 4;
      int maxSpdBadgeX = rightColMaxSpdX + (w_right_maxSpd - badgeW_maxSpd) / 2;
      int maxSpdBadgeY = maxSpdY - 18;
      drawAARoundRect(display, maxSpdBadgeX, maxSpdBadgeY, badgeW_maxSpd, badgeH_maxSpd, 2, TFT_MAGENTA);
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_MAGENTA);
      display.setCursor(maxSpdBadgeX + 3 - badgeBx_maxSpd, maxSpdBadgeY - badgeBy_maxSpd + 2);
      display.print("MAX");

      int kmhMaxX = rightColMaxSpdX + (w_right_maxSpd - w_kmh_unit_maxSpd) / 2;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
      display.setTextColor(TFT_MAGENTA);
      display.setCursor(kmhMaxX, maxSpdY - 1);
      display.print(speedUnitLabel(UNITS_IMPERIAL));
    }

    if (!c.inWidget) {
      int maxSpdTop = maxSpdY + std::min((int)ds15_refY1, -18);
      int maxSpdBottom = maxSpdY + (int)ds15_refY1 + (int)ds15_fontH;
      noteFootprint(c, WELEM_MAX_SPEED, maxSpdNumAreaX - 2, maxSpdTop - 2,
                    currentMaxSpdWidth + 4, maxSpdBottom - maxSpdTop + 4);
      if (SHOW_ELEMENT_BOUNDS)
        drawDebugBox(display, maxSpdNumAreaX - 2, maxSpdTop - 2,
                     currentMaxSpdWidth + 4, maxSpdBottom - maxSpdTop + 4);
    }
  }
}

// ----------------------------------------------------------------------------
// Fuel-litres readout.
// ----------------------------------------------------------------------------
static void drawElemFuelLtrs(ElemCtx &c, const SensorSnapshot &displaySnap) {
  // --- Fuel Liters (FUEL_INT_DIGITS + dot + FUEL_DEC_DIGITS cells) ---
  // The shipped default (1 + 1) gives 3 cells, so the readout caps at 9.5 L;
  // users who log more than 9.9 L raise FUEL_INT_DIGITS to 2 in the WebUI
  // ("Fuel & Battery" card -> Fuel LTRS -> Integer Digits).
  float displayFuelLtrs = displaySnap.fuelLiters;
  if (UNITS_IMPERIAL) displayFuelLtrs = litersToGal(displaySnap.fuelLiters);
  displayFuelLtrs = clampToCells(displayFuelLtrs, FUEL_INT_DIGITS, FUEL_DEC_DIGITS);
  static float lastDispFuelLtrs = -1.0f;
  static unsigned long lastFuelUpdate = 0;
  if (c.show && (c.forceDraw || (IN_BAND_BUDGET &&
      ((fabsf(displayFuelLtrs - lastDispFuelLtrs) >= 0.1f && (REFRESH_FUEL_MS == 0 || c.now - lastFuelUpdate >= (unsigned long)REFRESH_FUEL_MS)) || c.forceDraw)))) {
    lastFuelUpdate = c.now;
    lastDispFuelLtrs = displayFuelLtrs;
    componentUpdated = true;

    int fuelCenterX = BIG_CENTER_X + c.cx;
    int fuelY = BIG_CENTER_Y + c.cy;

    static uint16_t w_fuel_unit = 0;
    static int fuelLayoutMode = -1;
    int fuelMode = UNITS_IMPERIAL ? 1 : 0;
    if (fuelLayoutMode != fuelMode) {
      fuelLayoutMode = fuelMode;
      int16_t tfx1, tfx2;
      uint16_t tfth;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
      display.getTextBounds(fuelUnitLabel(UNITS_IMPERIAL), 0, 0, &tfx1, &tfx2, &w_fuel_unit, &tfth);
    }
    static int fuelCells[MAX_CELLS] = {0};
    static int fuelCellW = 0, fuelCellsCount = 0;
    static CellRunCache fuelRun = {};
    static StaticTextCache fuelUnitTxt = {};
    if (c.layoutReset) fuelCellsCount = 0;
    if (fuelCellsCount == 0) {
      fuelCellsCount = clampCells(FUEL_INT_DIGITS + 1 + FUEL_DEC_DIGITS);
      measureDs15Cells(fuelCells, fuelCellW, fuelCellsCount, FUEL_INT_DIGITS);
    }

    char fuelStr[12];
    snprintf(fuelStr, sizeof(fuelStr), "%.*f", FUEL_DEC_DIGITS, displayFuelLtrs);

    int totalW = fuelCellW + 4 + w_fuel_unit;
    int fuelNumAreaX = applyAlign(fuelCenterX, totalW, c.align);
    int unitX = fuelNumAreaX + fuelCellW + 4;

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell: only the digits that changed are erased and repainted. Every
    // erase box stops at the cell's right edge, so the unit label to the right
    // and the rows above/below are never covered.
    drawDsCells(display, fuelRun, fuelCells, fuelCellsCount, fuelNumAreaX,
                fuelY, fuelStr, TFT_CYAN, FUEL_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS),
                ghost_color, c.forceDraw);
    // Static unit label: repaints only on a full redraw or when it moves.
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    drawStaticText(display, fuelUnitTxt, unitX, fuelY - 1,
                   fuelUnitLabel(UNITS_IMPERIAL), TFT_CYAN, c.forceDraw);

    noteFootprint(c, WELEM_FUEL_LTRS, fuelNumAreaX - 2, fuelY + (int)ds15_refY1 - 2, totalW + 4,
                  (int)ds15_fontH + 4);
    if (!c.inWidget && SHOW_ELEMENT_BOUNDS)
      drawDebugBox(display, fuelNumAreaX - 2, fuelY + (int)ds15_refY1 - 2, totalW + 4,
                   (int)ds15_fontH + 4);
  }
}

// ----------------------------------------------------------------------------
// Odometer readout (the weather-repaint re-run flag stays the file-scope weatherPaintedFrame).
// ----------------------------------------------------------------------------
static void drawElemOdo(ElemCtx &c, const SensorSnapshot &displaySnap) {
  double displayOdo = (UNITS_IMPERIAL ? kmToMi(displaySnap.totalDistanceKm)
                                       : displaySnap.totalDistanceKm);
  // Cap to ODO_INT_DIGITS cells: 100000.0 km formats 8 chars for the 7 cells of
  // the shipped config and indexes odoCells[] below zero (issue #7). Display
  // only - the stored odometer keeps its full value.
  {
    double odoHi = pow(10.0, (double)clampCells(ODO_INT_DIGITS)) - (ODO_DEC_DIGITS > 0 ? 0.5 : 1.0);
    if (displayOdo > odoHi) displayOdo = odoHi;
  }
  if (c.show && (c.forceDraw || (fabs(displayOdo - lastDispOdo) >= 0.1 ||
      weatherPaintedFrame))) {
    lastDispOdo = displayOdo;
    componentUpdated = true;
    static uint16_t w_odo_unit_max = 0, h_odo_max = 0;
    static int odoLayoutMode = -1;
    int odoMode = UNITS_IMPERIAL ? 1 : 0;
    if (odoLayoutMode != odoMode) {
      odoLayoutMode = odoMode;
      int16_t tx1, ty1;
      uint16_t tw1, th1, tw2, th2;
      display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
      display.getTextBounds("999999.9", 0, 0, &tx1, &ty1, &tw1, &th1);
      h_odo_max = th1;
      display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
      display.getTextBounds(odoUnitLabel(UNITS_IMPERIAL), 0, 0, &tx1, &ty1, &tw2, &th2);
      w_odo_unit_max = tw2;
      if (th2 > h_odo_max) h_odo_max = th2;
    }
    static int odoCells[MAX_CELLS] = {0};
    static int odoCellW = 0, odoCellsCount = 0;
    static CellRunCache odoRun = {};
    static StaticTextCache odoUnitTxt = {};
    if (c.layoutReset) odoCellsCount = 0;
    if (odoCellsCount == 0) {
      odoCellsCount = clampCells(ODO_INT_DIGITS + 1 + ODO_DEC_DIGITS);
      measureDs15Cells(odoCells, odoCellW, odoCellsCount, ODO_INT_DIGITS);
    }
    int odoUnitGap = 1;
    int odoCellX = BIG_CENTER_X + c.cx - ((odoCellW + odoUnitGap + w_odo_unit_max) / 2);
    int odoUnitX = odoCellX + odoCellW + odoUnitGap;

    char odoNumStr[20];
    snprintf(odoNumStr, sizeof(odoNumStr), "%.*f", ODO_DEC_DIGITS, displayOdo);

    int16_t odoY = (BIG_CENTER_Y + c.cy) - h_odo_max - ds15_refY1;
    int odoClearY = odoY + ds15_refY1 - 2;
    int odoClearW = odoCellW + odoUnitGap + w_odo_unit_max + 4;

    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    // Per-cell repaint. The weather widget is drawn before this and may have
    // covered part of the readout, so a frame in which it painted repaints
    // every cell (that is the only reason this block runs at all then).
    drawDsCells(display, odoRun, odoCells, odoCellsCount, odoCellX, odoY,
                odoNumStr, TFT_WHITE, ODO_INT_DIGITS, (c.inWidget ? false : SHOW_GHOST_DIGITS),
                ghost_color, c.forceDraw || weatherPaintedFrame);

    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    drawStaticText(display, odoUnitTxt, odoUnitX, odoY,
                   odoUnitLabel(UNITS_IMPERIAL), TFT_WHITE,
                   c.forceDraw || weatherPaintedFrame);
    noteFootprint(c, WELEM_ODO, odoCellX - 2, odoClearY, odoClearW, h_odo_max + 4);
    if (!c.inWidget) drawDebugBox(display, odoCellX - 2, odoClearY, odoClearW, h_odo_max + 4);
  }
}

// Startup ramp: smoothly scale display values from 0 to actual over ~3s.
// Shared by the classic frame and the widget frame, so switching modes
// mid-ramp cannot make the values jump.
static SensorSnapshot rampedSnapshot(const SensorSnapshot &snap) {
  SensorSnapshot displaySnap = snap;
  unsigned long rampElapsed = millis() - g_startupTime;
  if (rampElapsed < STARTUP_RAMP_DURATION_MS) {
    float t = (float)rampElapsed / (float)STARTUP_RAMP_DURATION_MS;
    float rampFactor = t * (2.0f - t);
    displaySnap.currentSpeed *= rampFactor;
    displaySnap.fuelLiters *= rampFactor;
    displaySnap.fuelPercentage = (int)(displaySnap.fuelPercentage * rampFactor);
    displaySnap.batteryVoltage *= rampFactor;
    displaySnap.engineTemperature *= rampFactor;
    displaySnap.satellites = (int)(displaySnap.satellites * rampFactor);
    displaySnap.instantKml *= rampFactor;
    displaySnap.averageKml *= rampFactor;
    displaySnap.averageSpeed *= rampFactor;
  }
  return displaySnap;
}

void updateBigDisplay(const SensorSnapshot &snap) {
  // Widget mode replaces the classic dashboard with the stored document.
  // Mode on with nothing stored keeps drawing classic frames and derives a
  // starter layout at the end of this pass (the renderers record their
  // footprints while drawing); layout.reset returns here via layoutErase().
  const bool widgetActive = ENABLE_WIDGET_MODE && layoutStored();
  static bool wasWidgetMode = false;
  if (widgetActive != wasWidgetMode) {
    wasWidgetMode = widgetActive;
    forceFullRedraw = true;  // wipe whatever the other mode left on panel
  }

  // Detect a units-system toggle (metric <-> imperial). On change, force a
  // full redraw so every unit label (KM/H, KM/L, MI, GAL, deg F) and the
  // converted values repaint in one frame. The POST handler already sets
  // forceFullRedraw on save; this is defense-in-depth for any other path.
  static int lastUnitsMode = 0;
  static bool unitsInit = false;
  int unitsMode = UNITS_IMPERIAL ? 1 : 0;
  if (unitsInit && unitsMode != lastUnitsMode) {
    forceFullRedraw = true;
  }
  lastUnitsMode = unitsMode;
  unitsInit = true;

  // Trip-reset confirmation (issue #17): when the button, the Web UI or a
  // factory reset zeroes the trip, repaint the whole panel in one frame so the
  // trip widgets snap to 0 instead of easing down over several refreshes.
  static unsigned long lastTripResetNotice = 0;
  if (tripResetNoticeMs != lastTripResetNotice) {
    lastTripResetNotice = tripResetNoticeMs;
    forceFullRedraw = true;
  }

  if (widgetActive) {
    updateWidgetFrame(snap);
    return;
  }

  // (frame statics hoisted to file scope above: the widget
  // renderers share the caches with this classic pass)
  SensorSnapshot displaySnap = rampedSnapshot(snap);
  display.startWrite();

  // Diagnostics: per-phase frame timing, logged only when the frame exceeds
  // the 60 FPS budget (33ms). Breakdown points at the guilty component.
  g_tFrame0 = millis();
  unsigned long tAfterSpeed = g_tFrame0, tAfterOdo = g_tFrame0, tAfterWeather = g_tFrame0;
  unsigned long tClockMs = 0;
  unsigned long tAfterSb = g_tFrame0, tAfterMid = g_tFrame0;

  bool forceDraw =
      firstRun || forceFullRedraw;
  bool layoutReset = forceFullRedraw;
  if (forceFullRedraw) {
    display.fillScreen(TFT_BLACK);
    forceFullRedraw = false;
  }
  componentUpdated = false;
  weatherPaintedFrame = false;
  int16_t x1, y1, tx1, ty1;
  uint16_t w, h;
  unsigned long now = millis();

  // Classic-frame rendering context: anchors are the OFFSET_* values and
  // visibility the SHOW_ELEMENT_* cfg, so every block behaves exactly as
  // before; the widget pass builds the same struct with cell anchors.
  ElemCtx c;
  c.now = now;
  c.forceDraw = forceDraw;
  c.layoutReset = layoutReset;
  c.inWidget = false;
  c.bg = TFT_BLACK;
  c.align = ALIGN_CENTER;

  c.cx = OFFSET_BIG_SPEED_UNIT_X;
  c.cy = OFFSET_BIG_SPEED_UNIT_Y;
  c.show = SHOW_ELEMENT_SPEED_UNIT;
  drawElemSpeedUnit(c);
  c.cx = OFFSET_BIG_SIGNATURE_X;
  c.cy = OFFSET_BIG_SIGNATURE_Y;
  c.show = SHOW_ELEMENT_SIGNATURE;
  drawElemSignature(c);

  c.cx = OFFSET_HALL_ICON_X;
  c.cy = OFFSET_HALL_ICON_Y;
  c.show = SHOW_ELEMENT_SPEED_SOURCE;
  drawElemSpeedSource(c, displaySnap);

  c.cx = OFFSET_BLE_ICON_X;
  c.cy = OFFSET_BLE_ICON_Y;
  c.show = SHOW_ELEMENT_BLE;
  drawElemBle(c);

  unsigned long tClock0 = now;
  // Measure DS-DIGIT_28px digit metrics once, before the time/date row uses
  // them for fixed-slot positioning (this also loads the VLW font the row
  // needs).
  ensureDs15Metrics();
  c.cx = OFFSET_BIG_TIME_X;
  c.cy = OFFSET_BIG_TIME_Y;
  c.show = SHOW_ELEMENT_TIME;
  c.cx2 = OFFSET_BIG_DATE_X;
  c.cy2 = OFFSET_BIG_DATE_Y;
  c.show2 = SHOW_ELEMENT_DATE;
  drawElemClock(c, displaySnap);
  tClockMs = millis() - tClock0;

  int currentSpeed = (UNITS_IMPERIAL ? (int)(kmhToMph(displaySnap.currentSpeed) + 0.5f)
                                     : (int)displaySnap.currentSpeed);
  // Cap to the configured digit count: 100 km/h with SPEED_DIGITS=2 formats 3
  // chars for 2 cells, and the right-align index goes negative (issue #7).
  // A negative speed would put '-' through the digit tables, so floor at 0.
  if (currentSpeed < 0) currentSpeed = 0;
  else {
    int spdHi = (int)powf(10.0f, (float)clampCells(SPEED_DIGITS)) - 1;
    if (currentSpeed > spdHi) currentSpeed = spdHi;
  }
  c.cx = OFFSET_BIG_SPEED_NUM_X;
  c.cy = OFFSET_BIG_SPEED_NUM_Y;
  c.align = ALIGN_BIG_SPEED_NUM;
  c.show = SHOW_ELEMENT_SPEED;
  drawElemSpeed(c, currentSpeed);
  tAfterSpeed = millis();

  // endWrite + slow-frame diagnostics, shared by the deferral early-return and
  // the normal end of frame.
  auto finishFrame = [&]() {
    display.endWrite();
    unsigned long tFrameEnd = millis();
    if (tFrameEnd - g_tFrame0 > 33) {
      logPrintf("SLOW FRAME %lums: time+spd=%lu sb=%lu mid=%lu wx=%lu odo=%lu tail=%lu clk=%lu spr=%lu heap=%lu maxAlloc=%lu sp=%d fallback=%d\n",
                (unsigned long)(tFrameEnd - g_tFrame0),
                (unsigned long)(tAfterSpeed - g_tFrame0),
                (unsigned long)(tAfterSb - tAfterSpeed),
                (unsigned long)(tAfterMid - tAfterSb),
                (unsigned long)(tAfterWeather - tAfterMid),
                (unsigned long)(tAfterOdo - tAfterWeather),
                (unsigned long)(tFrameEnd - tAfterOdo),
                (unsigned long)tClockMs, (unsigned long)tSprMs,
                (unsigned long)ESP.getFreeHeap(),
                (unsigned long)ESP.getMaxAllocHeap(),
                (int)speedSpriteValid(), (int)isSpeedFallback());
    }
  };

  // Defer the throttle-gated lower-priority components (odo, sidebars, middle
  // row, weather) when this frame's top phases (clock + speed sprite)
  // already ate the 16.6ms 60FPS budget. A deferral is never repeated two
  // frames in a row, so those components always make progress at their own
  // REFRESH_* cadence.
  static bool frameDeferredLast = false;
  bool frameDeferRest =
      !forceDraw && !frameDeferredLast &&
      (millis() - g_tFrame0) > FRAME_DEFER_MS;
  frameDeferredLast = frameDeferRest;
  if (frameDeferRest) {
    tAfterOdo = tAfterSb = tAfterMid = tAfterWeather = millis();
    finishFrame();
    return;
  }

  // --- SIDEBARS: Engine Temp & Fuel ---
  // (sidebar ease state and the easeOutCubic curve moved to file scope so
  // the bar renderers share them with this state machine)
  updateSidebarEase(displaySnap, now, forceDraw);

  c.cx = SIDEBAR_LEFT_X;
  c.cy = SIDEBAR_LEFT_Y;
  c.show = SHOW_ELEMENT_SIDEBAR_TEMP;
  drawElemBarTemp(c, displaySnap);

  c.cx = SIDEBAR_RIGHT_X;
  c.cy = SIDEBAR_RIGHT_Y;
  c.show = SHOW_ELEMENT_SIDEBAR_FUEL;
  drawElemBarFuel(c, displaySnap);

  updateBottomRowState(displaySnap);
  measureBottomRow(layoutReset);

  tAfterSb = millis();

  c.cx = OFFSET_BIG_SAT_X;
  c.cy = OFFSET_BIG_SAT_Y;
  c.align = ALIGN_BIG_SAT;
  c.show = SHOW_ELEMENT_SAT;
  drawElemSat(c);

  c.cx = OFFSET_BIG_TMR_X;
  c.cy = OFFSET_BIG_TMR_Y;
  c.align = ALIGN_BIG_TMR;
  c.show = SHOW_ELEMENT_TMR;
  drawElemAccel(c);

  c.cx = OFFSET_BIG_TMR_X;
  c.cy = OFFSET_BIG_TMR_Y;
  c.align = ALIGN_BIG_TMR;
  c.show = SHOW_ELEMENT_TMR;
  drawElemTmr(c);

  c.cx = OFFSET_BIG_BAT_X;
  c.cy = OFFSET_BIG_BAT_Y;
  c.align = ALIGN_BIG_BAT;
  c.show = SHOW_ELEMENT_BAT;
  drawElemBat(c);

  c.cx = OFFSET_INST_KML_X;
  c.cy = OFFSET_INST_KML_Y;
  c.align = ALIGN_INST_KML;
  c.show = SHOW_ELEMENT_INST_KML;
  drawElemInstKml(c, displaySnap);

  c.cx = OFFSET_AVG_KML_X;
  c.cy = OFFSET_AVG_KML_Y;
  c.align = ALIGN_AVG_KML;
  c.show = SHOW_ELEMENT_AVG_KML;
  drawElemAvgKml(c, displaySnap);

  c.cx = OFFSET_AVG_SPEED_X;
  c.cy = OFFSET_AVG_SPEED_Y;
  c.align = ALIGN_AVG_SPEED;
  c.show = SHOW_ELEMENT_AVG_SPEED;
  drawElemAvgSpeed(c, displaySnap);

  c.cx = OFFSET_MAX_SPEED_X;
  c.cy = OFFSET_MAX_SPEED_Y;
  c.align = ALIGN_MAX_SPEED;
  c.show = SHOW_ELEMENT_MAX_SPEED;
  drawElemMaxSpeed(c, displaySnap);

  c.cx = OFFSET_FUEL_LTRS_X;
  c.cy = OFFSET_FUEL_LTRS_Y;
  c.align = ALIGN_FUEL_LTRS;
  c.show = SHOW_ELEMENT_FUEL_LTRS;
  drawElemFuelLtrs(c, displaySnap);

  tAfterMid = millis();


  // ----------------------------------------------------------------------------
  // Weather Widget Rendering
  // ----------------------------------------------------------------------------
  static int lastWx = -999;
  static int lastWy = -999;
  static bool lastWeatherShow = false;
  static float lastTemp = -999.0f;
  static int lastHum = -1;
  static int lastCode = -1;
  static char lastSunset[8] = "";
  static char lastSunrise[8] = "";
  static char lastCity[48] = "";
  static bool lastWeatherNight = false;
  static int lastWw = -1, lastWh = -1;  // size the card was last drawn at

  // OFFSET_WEATHER_X/Y name the card's centre, so a wider or taller card grows
  // out from the point the user placed instead of sliding right and down.
  int cw, ch;
  weatherCardSize(cw, ch);
  int wx = BIG_CENTER_X + OFFSET_WEATHER_X - cw / 2;
  int wy = BIG_CENTER_Y + OFFSET_WEATHER_Y - ch / 2;
  bool weatherSizeChanged = (lastWw != cw || lastWh != ch);
  bool showWeather = SHOW_ELEMENT_WEATHER;

  bool weatherNight = weatherIsNight(displaySnap);
  bool weatherNightChanged = (weatherNight != lastWeatherNight);

  const char *dispCitySrc = g_weatherData.cityName;

  if ((lastWx != wx || lastWy != wy || lastWeatherShow != showWeather ||
       weatherSizeChanged || forceDraw) && lastWeatherShow) {
    // Erase at the size the card had last frame, not its current one: shrinking
    // the widget would otherwise leave the wider card it replaced on the panel.
    display.fillRect(lastWx - 2, lastWy - 2, lastWw + 4, lastWh + 4, TFT_BLACK);
  }

  bool weatherChanged = (g_weatherData.temperature != lastTemp ||
                         g_weatherData.humidity != lastHum ||
                         g_weatherData.weatherCode != lastCode ||
                         strcmp(g_weatherData.sunsetTime, lastSunset) != 0 ||
                         strcmp(g_weatherData.sunriseTime, lastSunrise) != 0 ||
                         strcmp(dispCitySrc, lastCity) != 0) ||
                        weatherNightChanged;

  if (showWeather) {
    if (weatherChanged || lastWx != wx || lastWy != wy || weatherSizeChanged ||
        lastWeatherShow != showWeather || forceDraw) {
      lastTemp = g_weatherData.temperature;
      lastHum = g_weatherData.humidity;
      lastCode = g_weatherData.weatherCode;
      copyWeatherText(lastSunset, sizeof(lastSunset), g_weatherData.sunsetTime);
      copyWeatherText(lastSunrise, sizeof(lastSunrise), g_weatherData.sunriseTime);
      strncpy(lastCity, dispCitySrc, sizeof(lastCity) - 1);
      lastCity[sizeof(lastCity) - 1] = 0;
      lastWx = wx;
      lastWy = wy;
      lastWw = cw;
      lastWh = ch;
      lastWeatherShow = showWeather;
      lastWeatherNight = weatherNight;

      drawWeatherWidget(wx, wy, displaySnap, forceDraw);
      weatherPaintedFrame = true;
    }
  } else {
    lastWeatherShow = false;
  }
  tAfterWeather = millis();

  c.cx = OFFSET_BIG_ODO_X;
  c.cy = OFFSET_BIG_ODO_Y;
  c.show = SHOW_ELEMENT_ODO;
  drawElemOdo(c, displaySnap);
  tAfterOdo = millis();

  finishFrame();

  // First widget-mode frames: the mode is on and no document exists, and this
  // pass has just recorded every visible element's footprint - derive the
  // starter layout from them and persist it. The next frame draws widgets.
  if (ENABLE_WIDGET_MODE && !layoutStored()) layoutDeriveFromClassic();
}

// ----------------------------------------------------------------------------
// Weather Widget Render Helpers & Implementation
// ----------------------------------------------------------------------------
static const char* getWindCardinal(float degrees) {
  if (degrees < 22.5f || degrees >= 337.5f) return "N";
  if (degrees < 67.5f) return "NE";
  if (degrees < 112.5f) return "E";
  if (degrees < 157.5f) return "SE";
  if (degrees < 202.5f) return "S";
  if (degrees < 247.5f) return "SW";
  if (degrees < 292.5f) return "W";
  return "NW";
}

void drawWeatherIcon(int cx, int cy, int size, int weatherCode, bool isNight) {
  int iconType = 0; // 0: Sun/Moon, 1: Cloud, 2: Rain, 3: Storm, 4: Snow, 5: Fog
  switch (weatherCode) {
    case 0: iconType = 0; break;
    case 1: case 2: case 3: iconType = 1; break;
    case 45: case 48: iconType = 5; break;
    case 51: case 53: case 55:
    case 61: case 63: case 65:
    case 80: case 81: case 82: iconType = 2; break;
    case 95: case 96: case 99: iconType = 3; break;
    default: iconType = 4; break;
  }
  
  if (iconType == 0) {
    if (isNight) {
      display.fillCircle(cx + 2, cy - 2, size * 0.4, TFT_WHITE);
      display.fillCircle(cx - 2, cy - 4, size * 0.35, TFT_BLACK);
    } else {
      display.fillCircle(cx, cy, size * 0.35, TFT_YELLOW);
      for (int angle = 0; angle < 360; angle += 45) {
        float rad = angle * DEG_TO_RAD;
        int x0 = cx + cos(rad) * (size * 0.42);
        int y0 = cy + sin(rad) * (size * 0.42);
        int x1 = cx + cos(rad) * (size * 0.58);
        int y1 = cy + sin(rad) * (size * 0.58);
        display.drawLine(x0, y0, x1, y1, TFT_YELLOW);
      }
    }
  } else if (iconType == 1) {
    uint16_t cloudColor = display.color565(200, 200, 200);
    int r_main = size * 0.28;
    int r_left = size * 0.2;
    int r_right = size * 0.18;
    display.fillCircle(cx, cy - size * 0.05, r_main, cloudColor);
    display.fillCircle(cx - size * 0.2, cy + size * 0.08, r_left, cloudColor);
    display.fillCircle(cx + size * 0.2, cy + size * 0.08, r_right, cloudColor);
    display.fillRect(cx - size * 0.2, cy + size * 0.08, size * 0.4, size * 0.12, cloudColor);
  } else if (iconType == 2) {
    uint16_t cloudColor = display.color565(120, 130, 140);
    int r_main = size * 0.24;
    int r_left = size * 0.18;
    int r_right = size * 0.16;
    int c_cy = cy - size * 0.08;
    display.fillCircle(cx, c_cy - size * 0.05, r_main, cloudColor);
    display.fillCircle(cx - size * 0.18, c_cy + size * 0.08, r_left, cloudColor);
    display.fillCircle(cx + size * 0.18, c_cy + size * 0.08, r_right, cloudColor);
    display.fillRect(cx - size * 0.18, c_cy + size * 0.08, size * 0.36, size * 0.12, cloudColor);
    
    uint16_t rainColor = display.color565(100, 180, 255);
    for (int i = -1; i <= 1; i++) {
      int rx = cx + i * (size * 0.18);
      int ry = cy + size * 0.16;
      display.drawLine(rx, ry, rx - 3, ry + 8, rainColor);
    }
  } else if (iconType == 3) {
    uint16_t cloudColor = display.color565(100, 110, 120);
    int r_main = size * 0.24;
    int r_left = size * 0.18;
    int r_right = size * 0.16;
    int c_cy = cy - size * 0.08;
    display.fillCircle(cx, c_cy - size * 0.05, r_main, cloudColor);
    display.fillCircle(cx - size * 0.18, c_cy + size * 0.08, r_left, cloudColor);
    display.fillCircle(cx + size * 0.18, c_cy + size * 0.08, r_right, cloudColor);
    display.fillRect(cx - size * 0.18, c_cy + size * 0.08, size * 0.36, size * 0.12, cloudColor);
    
    uint16_t rainColor = display.color565(100, 180, 255);
    display.drawLine(cx - size * 0.18, cy + size * 0.16, cx - size * 0.18 - 2, cy + size * 0.16 + 6, rainColor);
    display.drawLine(cx + size * 0.18, cy + size * 0.16, cx + size * 0.18 - 2, cy + size * 0.16 + 6, rainColor);

    uint16_t boltColor = TFT_YELLOW;
    int lx = cx - 2;
    int ly = cy + size * 0.08;
    display.drawLine(lx + 2, ly, lx - 4, ly + 8, boltColor);
    display.drawLine(lx - 4, ly + 8, lx + 1, ly + 8, boltColor);
    display.drawLine(lx + 1, ly + 8, lx - 5, ly + 16, boltColor);
  } else if (iconType == 4) {
    uint16_t cloudColor = display.color565(180, 190, 200);
    int r_main = size * 0.24;
    int r_left = size * 0.18;
    int r_right = size * 0.16;
    int c_cy = cy - size * 0.08;
    display.fillCircle(cx, c_cy - size * 0.05, r_main, cloudColor);
    display.fillCircle(cx - size * 0.18, c_cy + size * 0.08, r_left, cloudColor);
    display.fillCircle(cx + size * 0.18, c_cy + size * 0.08, r_right, cloudColor);
    display.fillRect(cx - size * 0.18, c_cy + size * 0.08, size * 0.36, size * 0.12, cloudColor);
    
    for (int i = -1; i <= 1; i++) {
      int sx = cx + i * (size * 0.18);
      int sy = cy + size * 0.18;
      display.fillCircle(sx, sy, 1.5, TFT_WHITE);
    }
  } else {
    uint16_t fogColor = display.color565(170, 180, 190);
    for (int i = -1; i <= 1; i++) {
      int fy = cy + i * (size * 0.16);
      int fw = size * (0.8 - abs(i) * 0.15);
      display.fillRect(cx - fw / 2, fy, fw, 2, fogColor);
    }
  }
}

// The weather card body at an explicit rect with explicit style. The classic
// call below wraps this with the CFG-derived anchor/size and the stock
// weather-card colors; the widget pass calls it directly with the widget's
// own rect and colors. The card paints itself whole (chrome included), so
// callers only gate on content/position/geometry changes.
static void drawWeatherWidgetRect(int wx, int wy, int w, int h,
                                  const SensorSnapshot &snap, uint16_t cardBg,
                                  uint16_t borderCol, int radius) {
  fillAARoundRect(display, wx, wy, w, h, radius, cardBg);
  drawAARoundRect(display, wx, wy, w, h, radius, borderCol);
  
  if (!g_weatherData.valid) {
    display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
    display.setTextColor(display.color565(150, 150, 150));
    display.setCursor(wx + 20, wy + h / 2 + 6);
    display.print("Weather Offline (waiting for phone...)");
    return;
  }
  
  bool isNight = weatherIsNight(snap);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");

  char dispCity[48];
  const char *citySrc = g_weatherData.cityName;
  // UTF-8-safe copy: a localized name longer than the field is cut on a
  // character boundary, not through a multi-byte sequence.
  copyFixed(dispCity, sizeof(dispCity), citySrc);

  char tempStr[16];
  // Imperial mode converts to °F for display; the stored value stays °C.
  snprintf(tempStr, sizeof(tempStr), "%.0f",
           UNITS_IMPERIAL ? cToF(g_weatherData.temperature)
                          : g_weatherData.temperature);
  char humStr[16];
  snprintf(humStr, sizeof(humStr), "%d%%", g_weatherData.humidity);
  char windStr[24];
  // Wind: metric shows m/s (Open-Meteo sends km/h), imperial shows mph.
  float windVal = UNITS_IMPERIAL ? kmhToMph(g_weatherData.windSpeed)
                                 : g_weatherData.windSpeed / 3.6f;
  const char* windDir = getWindCardinal(g_weatherData.windDirection);
  snprintf(windStr, sizeof(windStr), "%.1f %s", windVal, windDir);
  const char *sunsetStr = g_weatherData.sunsetTime[0] != 0 ? g_weatherData.sunsetTime : "--:--";

  // Measure every text so the row can be spaced equally at runtime.
  int16_t bx1, by1; uint16_t tw, th;
  display.getTextBounds(dispCity, 0, 0, &bx1, &by1, &tw, &th);
  int cityW = tw;
  display.getTextBounds(tempStr, 0, 0, &bx1, &by1, &tw, &th);
  int tempNumW = tw;
  // The Conthrax VLW fonts only carry ASCII, so the degree symbol is drawn as
  // a small ring: account for it (3px) plus the trailing "C" in the span.
  display.getTextBounds("C", 0, 0, &bx1, &by1, &tw, &th);
  int tempW = tempNumW + 3 + tw;
  display.getTextBounds(humStr, 0, 0, &bx1, &by1, &tw, &th);
  int humW = tw;
  display.getTextBounds(windStr, 0, 0, &bx1, &by1, &tw, &th);
  int windW = tw;
  display.getTextBounds(sunsetStr, 0, 0, &bx1, &by1, &tw, &th);
  int sunsetW = tw;

  // Icon extents (pixels right of the icon anchor) + 12px icon-to-text gap.
  // Stat placement: use the narrowest layout that still holds everything. One
  // row first, because that is the arrangement the widget has always had; only
  // when it genuinely cannot hold the stats does the card grow extra rows, and
  // those cost height - about 20px each, so the shipped 28px card keeps exactly
  // one row. Dropping a group (sunset first, then wind) is the last resort for a
  // card too narrow for its rows *and* too short to add another, where
  // overlapping text would be worse than a missing stat.
  const int maxRows = (h >= 60) ? 3 : (h >= 40) ? 2 : 1;
  bool showWind = true, showSunset = true;
  WeatherStatPlan plan = planWeatherStats(wx, w, 1, cityW, tempW, humW, windW, sunsetW,
                                          showWind, showSunset);
  for (int tryRows = 2; tryRows <= maxRows && !plan.fits; tryRows++) {
    plan = planWeatherStats(wx, w, tryRows, cityW, tempW, humW, windW, sunsetW,
                            showWind, showSunset);
  }
  while (!plan.fits && (showSunset || showWind)) {
    if (showSunset) showSunset = false; else showWind = false;
    plan = planWeatherStats(wx, w, maxRows, cityW, tempW, humW, windW, sunsetW,
                            showWind, showSunset);
  }

  // Vertical layout: the rows the plan used, centred as a block in the card.
  // With a single row the row centre is exactly wy + h/2, so the offsets below
  // reduce to the pixels the widget has always used - text baseline wy+20, stat
  // icons wy+6, sunset icon wy+15, weather icon wy+14 - and a default-sized card
  // draws exactly what it did.
  const int rows = plan.used;
  int pitch = h / rows;
  if (pitch > 24) pitch = 24;   // a tall card centres its rows, it does not strand them
  int rowBaseY[3], rowIconTop[3];  // text datum / top of a 16px icon, per row
  for (int r = 0; r < rows; r++) {
    int cy = wy + h / 2 + (2 * r - rows + 1) * pitch / 2;
    rowBaseY[r] = cy + 6;
    rowIconTop[r] = cy - 8;
  }
  const int iconCY = rowBaseY[0] - 6;  // the weather icon shares row 0

  // Section 1: Weather Icon and City Name (fades out gracefully before temperature section)
  drawWeatherIcon(wx + 16, iconCY, 16, g_weatherData.weatherCode, isNight);

  // The city line runs up to the first stat that shares its row; once the stats
  // have wrapped to a row of their own, the city has the full width to itself.
  int fadeX1 = (plan.row[0] > 0) ? (wx + w - 6) : (plan.x[0] - 6);
  int fadeX0 = fadeX1 - 45;
  if (fadeX0 < wx + 48) fadeX0 = wx + 48;

  int nameEnd = wx + 28 + cityW;
  bool cityTruncated = nameEnd > fadeX1;

  if (fadeX1 > wx + 20) {
    // Clip to row 0 so the fade band cannot wash over the stats below it.
    int cityTop = (rows > 1) ? rowIconTop[0] : (wy + 2);
    int cityH = (rows > 1) ? pitch : (h - 4);
    display.setClipRect(wx + 20, cityTop, fadeX1 - (wx + 20), cityH);

    int curX = wx + 28;
    int len = strlen(dispCity);
    int i = 0;
    while (i < len) {
      unsigned char c = (unsigned char)dispCity[i];
      int charBytes = 1;
      if ((c & 0x80) == 0x00) charBytes = 1;
      else if ((c & 0xE0) == 0xC0) charBytes = 2;
      else if ((c & 0xF0) == 0xE0) charBytes = 3;
      else if ((c & 0xF8) == 0xF0) charBytes = 4;

      if (i + charBytes > len) charBytes = len - i;

      char cStr[8];
      memcpy(cStr, &dispCity[i], charBytes);
      cStr[charBytes] = '\0';
      i += charBytes;

      int cW = display.textWidth(cStr);

      if (cityTruncated) {
        if (curX + cW <= fadeX0) {
          display.setTextColor(TFT_WHITE, cardBg);
        } else if (curX < fadeX1) {
          float f = (float)(fadeX1 - curX) / (float)(fadeX1 - fadeX0);
          if (f < 0.0f) f = 0.0f;
          if (f > 1.0f) f = 1.0f;
          // Square the ratio to create a stronger, more pronounced quadratic fade-out
          f = f * f;
          display.setTextColor(blendColor(TFT_WHITE, cardBg, f), cardBg);
        } else {
          break;
        }
      } else {
        display.setTextColor(TFT_WHITE, cardBg);
      }

      display.setCursor(curX, rowBaseY[0]);
      display.print(cStr);
      curX += cW;
    }

    display.clearClipRect();
  }
  display.setTextColor(TFT_WHITE, cardBg);



  // The plan's slots, named the way the drawing code below reads.
  const int iconX1 = plan.x[0], iconX2 = plan.x[1], iconX3 = plan.x[2], iconX4 = plan.x[3];
  const int rowTemp = plan.row[0], rowHum = plan.row[1];
  const int rowWind = plan.row[2], rowSun = plan.row[3];

  // Section 2: Temperature
  int iconY1 = rowIconTop[rowTemp];
  display.fillCircle(iconX1 + 4, iconY1 + 11, 2, TFT_RED);
  display.fillRect(iconX1 + 3, iconY1 + 3, 2, 6, TFT_RED);
  display.drawCircle(iconX1 + 4, iconY1 + 11, 3, TFT_WHITE);
  display.drawRect(iconX1 + 2, iconY1 + 2, 3, 8, TFT_WHITE);
  
  display.setTextColor(display.color565(255, 120, 120));
  display.setCursor(iconX1 + 12, rowBaseY[rowTemp]);
  display.print(tempStr);
  int degX = iconX1 + 12 + tempNumW + 2;
  display.drawCircle(degX, rowBaseY[rowTemp] - 8, 2, display.color565(255, 120, 120));
  display.setCursor(degX + 3, rowBaseY[rowTemp]);
  display.print(UNITS_IMPERIAL ? "F" : "C");
  
  // Section 3: Humidity
  int iconY2 = rowIconTop[rowHum];
  display.fillCircle(iconX2 + 4, iconY2 + 9, 3, display.color565(100, 180, 255));
  display.fillTriangle(iconX2 + 4, iconY2 + 2, iconX2 + 1, iconY2 + 8, iconX2 + 7, iconY2 + 8, display.color565(100, 180, 255));
  
  display.setTextColor(display.color565(150, 200, 255));
  display.setCursor(iconX2 + 12, rowBaseY[rowHum]);
  display.print(humStr);
  
  // Section 4: Wind (dropped only when the card has no row left to hold it)
  if (showWind) {
    int iconY3 = rowIconTop[rowWind];
    display.fillRect(iconX3 + 1, iconY3 + 2, 1, 12, TFT_WHITE);
    display.fillRoundRect(iconX3 + 2, iconY3 + 3, 8, 4, 1, TFT_ORANGE);
    display.fillRect(iconX3 + 4, iconY3 + 3, 2, 4, TFT_WHITE);

    display.setTextColor(display.color565(180, 255, 180));
    display.setCursor(iconX3 + 12, rowBaseY[rowWind]);
    display.print(windStr);
  }
  
  // Section 5: Sunset (the first group to go if there is no room anywhere)
  if (showSunset) {
    int iconY4 = rowIconTop[rowSun] + 9;
    display.fillCircle(iconX4, iconY4, 4, TFT_YELLOW);
    display.fillRect(iconX4 - 4, iconY4 + 1, 8, 4, cardBg);
    display.drawFastHLine(iconX4 - 6, iconY4 + 1, 12, TFT_ORANGE);
    display.drawFastVLine(iconX4, iconY4 - 7, 3, TFT_RED);

    display.setTextColor(display.color565(255, 200, 100));
    display.setCursor(iconX4 + 12, rowBaseY[rowSun]);
    display.print(sunsetStr);
  }
}

// ============================================================================
// Widget mode (Phase 3): classic weather wrapper, frame driver, derivation
// ============================================================================

// Height of the widget title band: Conthrax-16 plus a little air.
static constexpr int WIDGET_TITLE_H = 18;

// "#rrggbb" or "#rgb" -> 565. Anything malformed reads back TFT_BLACK so a
// typo from the app can never throw the whole frame off; layout.cpp already
// validates the shape, this only decodes it.
static uint16_t parseHex565(const char *s) {
  auto nib = [](char ch) -> int {
    if (ch >= '0' && ch <= '9') return ch - '0';
    if (ch >= 'a' && ch <= 'f') return ch - 'a' + 10;
    if (ch >= 'A' && ch <= 'F') return ch - 'A' + 10;
    return -1;
  };
  if (!s || s[0] != '#') return TFT_BLACK;
  const size_t len = strlen(s + 1);
  int parts[3] = {0, 0, 0};
  if (len == 6) {
    for (int i = 0; i < 3; i++) {
      const int hi = nib(s[1 + 2 * i]), lo = nib(s[2 + 2 * i]);
      if (hi < 0 || lo < 0) return TFT_BLACK;
      parts[i] = hi * 16 + lo;
    }
  } else if (len == 3) {
    for (int i = 0; i < 3; i++) {
      const int v = nib(s[1 + i]);
      if (v < 0) return TFT_BLACK;
      parts[i] = v * 17;
    }
  } else {
    return TFT_BLACK;
  }
  return display.color565((uint8_t)parts[0], (uint8_t)parts[1], (uint8_t)parts[2]);
}

// The classic visibility flag behind each element id (starter-layout
// membership: widgets start out holding exactly what classic shows).
static bool classicElemVisible(int e) {
  switch (e) {
    case WELEM_SPEED:        return SHOW_ELEMENT_SPEED;
    case WELEM_SPEED_UNIT:   return SHOW_ELEMENT_SPEED_UNIT;
    case WELEM_SPEED_SOURCE: return SHOW_ELEMENT_SPEED_SOURCE;
    case WELEM_CLOCK:        return SHOW_ELEMENT_TIME;
    case WELEM_DATE:         return SHOW_ELEMENT_DATE;
    case WELEM_ODO:          return SHOW_ELEMENT_ODO;
    case WELEM_SAT:          return SHOW_ELEMENT_SAT;
    case WELEM_TMR:          return SHOW_ELEMENT_TMR;
    case WELEM_BAT:          return SHOW_ELEMENT_BAT;
    case WELEM_AVG_SPEED:    return SHOW_ELEMENT_AVG_SPEED;
    case WELEM_MAX_SPEED:    return SHOW_ELEMENT_MAX_SPEED;
    case WELEM_AVG_KML:      return SHOW_ELEMENT_AVG_KML;
    case WELEM_INST_KML:     return SHOW_ELEMENT_INST_KML;
    case WELEM_FUEL_LTRS:    return SHOW_ELEMENT_FUEL_LTRS;
    case WELEM_SIGNATURE:    return SHOW_ELEMENT_SIGNATURE;
    case WELEM_BLE:          return SHOW_ELEMENT_BLE;
    case WELEM_BAR_LEFT:     return SHOW_ELEMENT_SIDEBAR_TEMP;
    case WELEM_BAR_RIGHT:    return SHOW_ELEMENT_SIDEBAR_FUEL;
    default:                 return false;
  }
}

// Weather card repaint test, mirroring the classic pass's field-by-field
// gate. Position and forceDraw stay with each caller: the classic pass's own
// cache belongs to a pass that is not running while widgets are up.
static bool weatherContentChanged(const SensorSnapshot &snap) {
  static float lastTemp = -999.0f;
  static int lastHum = -1, lastCode = -1;
  static char lastSunset[8] = "", lastSunrise[8] = "", lastCity[48] = "";
  static bool lastNight = false;
  const bool night = weatherIsNight(snap);
  const bool changed = lastTemp != g_weatherData.temperature ||
                       lastHum != g_weatherData.humidity ||
                       lastCode != g_weatherData.weatherCode ||
                       strcmp(g_weatherData.sunsetTime, lastSunset) != 0 ||
                       strcmp(g_weatherData.sunriseTime, lastSunrise) != 0 ||
                       strcmp(g_weatherData.cityName, lastCity) != 0 ||
                       night != lastNight;
  if (changed) {
    lastTemp = g_weatherData.temperature;
    lastHum = g_weatherData.humidity;
    lastCode = g_weatherData.weatherCode;
    copyWeatherText(lastSunset, sizeof(lastSunset), g_weatherData.sunsetTime);
    copyWeatherText(lastSunrise, sizeof(lastSunrise), g_weatherData.sunriseTime);
    strncpy(lastCity, g_weatherData.cityName, sizeof(lastCity) - 1);
    lastCity[sizeof(lastCity) - 1] = 0;
    lastNight = night;
  }
  return changed;
}

// The classic weather card: same body, CFG-sized at the stock anchor with the
// stock weather-card colors. The call-site gate in the classic pass decides
// *when*; the card paints whole (chrome included) either way.
void drawWeatherWidget(int wx, int wy, const SensorSnapshot &snap, bool forceDraw) {
  (void)forceDraw;  // every caller gates already; the body has no partial mode
  int w, h;
  weatherCardSize(w, h);
  drawWeatherWidgetRect(wx, wy, w, h, snap, display.color565(15, 15, 15),
                        display.color565(45, 45, 45), 4);
}

// ----------------------------------------------------------------------------
// The widget-mode frame driver.
//
// Every stored widget gets its chrome (fill + AA border, optional title band),
// then its panel elements run through the same renderers as the classic pass
// with ctx.inWidget set: exact look, clipped to their cell. Weather widgets
// call the rect variant of the classic card with their own rect and colors.
// All drawing goes straight to the panel - the speed sprite stays the classic
// pass's own overlay (its renderers fall back to direct drawing cell by cell).
// ----------------------------------------------------------------------------
static void updateWidgetFrame(const SensorSnapshot &snap) {
  SensorSnapshot displaySnap = rampedSnapshot(snap);
  display.startWrite();
  g_tFrame0 = millis();

  static uint32_t lastGen = 0;
  const uint32_t gen = layoutGeneration();
  const bool forceDraw = firstRun || forceFullRedraw || gen != lastGen;
  lastGen = gen;
  const bool layoutReset = forceFullRedraw;
  firstRun = false;  // the widget pass owns its own first frame
  if (forceFullRedraw) {
    display.fillScreen(TFT_BLACK);
    forceFullRedraw = false;
  }

  const int count = layoutWidgetCount();
  if (count <= 0) {  // layout.reset wiped the document behind our back
    display.endWrite();
    return;          // widgetActive() turns false: classic + re-derive next frame
  }

  const unsigned long now = millis();
  updateSidebarEase(displaySnap, now, forceDraw);
  updateBottomRowState(displaySnap);
  measureBottomRow(layoutReset);

  for (int wi = 0; wi < count; wi++) {
    const WidgetDef *wd = layoutWidgetAt(wi);
    if (!wd) continue;
    const WidgetDef &w = *wd;
    const uint16_t bgCol = parseHex565(w.bg);
    const uint16_t borderCol = parseHex565(w.border);
    const bool hasTitle = w.title[0] != '\0';
    const int titleH = hasTitle ? WIDGET_TITLE_H : 0;

    if (w.kind == WK_WEATHER) {
      // The card paints its own chrome at the widget rect with the widget
      // colors; its repaint test mirrors the classic pass's gate.
      static int s_lastWx = -999, s_lastWy = -999;
      if (forceDraw || s_lastWx != w.x || s_lastWy != w.y ||
          weatherContentChanged(displaySnap)) {
        drawWeatherWidgetRect(w.x, w.y, w.w, w.h, displaySnap, bgCol, borderCol,
                              w.radius);
        s_lastWx = w.x;
        s_lastWy = w.y;
        weatherPaintedFrame = true;
      }
      continue;
    }

    // Panel chrome + title band: repainted only when the frame wiped
    // (boot / units / trip reset / new document). Elements erase with the
    // same bg and never reach the frame, so the chrome survives the frames
    // in between untouched.
    if (forceDraw) {
      fillAARoundRect(display, w.x, w.y, w.w, w.h, w.radius, bgCol);
      if (w.border[0])
        drawAARoundRect(display, w.x, w.y, w.w, w.h, w.radius, borderCol);
      if (hasTitle) {
        display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
        display.setTextDatum(MC_DATUM);
        display.setTextColor(parseHex565(w.titleColor), bgCol);
        display.drawCentreString(w.title, w.x + w.w / 2, w.y + titleH / 2, 1);
      }
    }

    // Uniform cell grid. The title band replaces the top pad (it is always
    // taller than any legal pad), so cells never slide under the title.
    const int bodyX = w.x + w.pad;
    const int bodyY = w.y + titleH;
    const int bodyW = w.w - 2 * (int)w.pad;
    const int bodyH = w.h - titleH - (int)w.pad;
    const int rows = constrain((int)w.rows, 1, 6);
    const int cols = constrain((int)w.cols, 1, 6);
    const int gap = w.gap;
    const int cw = (bodyW - (cols - 1) * gap) / cols;
    const int ch = (bodyH - (rows - 1) * gap) / rows;
    if (cw < 8 || ch < 8) continue;  // degenerate rect: chrome only

    int owner[6 * 6];
    for (int i = 0; i < rows * cols; i++) owner[i] = -1;

    for (int k = 0; k < (int)w.itemCount; k++) {
      const WidgetItem *it = &w.items[k];
      const int es = it->elem;
      if (es < 0 || es >= WELEM_COUNT) continue;
      const int cs = constrain((int)it->colSpan, 1, 3);
      const int rs = constrain((int)it->rowSpan, 1, 3);

      // Row-major scan for the first free block: items earlier in the array
      // claim cells first, so reordering a widget's element list in the app
      // visibly reorders the screen.
      int r0 = -1, c0 = -1;
      for (int r = 0; r + rs <= rows && r0 < 0; r++) {
        for (int c = 0; c + cs <= cols; c++) {
          bool free = true;
          for (int rr = r; rr < r + rs && free; rr++)
            for (int cc = c; cc < c + cs; cc++)
              if (owner[rr * cols + cc] != -1) { free = false; break; }
          if (free) { r0 = r; c0 = c; break; }
        }
      }
      if (r0 < 0) continue;  // grid full: extra items stay hidden by design
      for (int rr = r0; rr < r0 + rs; rr++)
        for (int cc = c0; cc < c0 + cs; cc++) owner[rr * cols + cc] = k;

      const int ex = bodyX + c0 * (cw + gap);
      const int ey = bodyY + r0 * (ch + gap);
      const int ew = cs * cw + (cs - 1) * gap;
      const int eh = rs * ch + (rs - 1) * gap;

      ElemCtx c = {};
      c.now = now;
      c.forceDraw = forceDraw;
      c.layoutReset = layoutReset;
      c.inWidget = true;
      c.bg = bgCol;
      c.align = ALIGN_CENTER;
      c.show = true;
      c.show2 = true;
      // BIG-style bodies anchor on BIG_CENTER_X/Y + cx, so handing them the
      // cell centre minus the big-display centre keeps them centred.
      c.cx = (ex + ew / 2) - BIG_CENTER_X;
      c.cy = (ey + eh / 2) - BIG_CENTER_Y;
      c.cx2 = c.cx;
      c.cy2 = c.cy;

      display.setClipRect(ex, ey, ew, eh);
      switch (es) {
        case WELEM_SPEED:        drawElemSpeed(c, (int)displaySnap.currentSpeed); break;
        case WELEM_SPEED_UNIT:   drawElemSpeedUnit(c); break;
        case WELEM_SPEED_SOURCE: drawElemSpeedSource(c, displaySnap); break;
        case WELEM_CLOCK:        c.show2 = false; drawElemClock(c, displaySnap); break;
        case WELEM_DATE:         c.show = false;  drawElemClock(c, displaySnap); break;
        case WELEM_ODO:          drawElemOdo(c, displaySnap); break;
        case WELEM_SAT:          drawElemSat(c); break;
        case WELEM_TMR:          drawElemTmr(c); break;
        case WELEM_BAT:          drawElemBat(c); break;
        case WELEM_AVG_SPEED:    drawElemAvgSpeed(c, displaySnap); break;
        case WELEM_MAX_SPEED:    drawElemMaxSpeed(c, displaySnap); break;
        case WELEM_AVG_KML:      drawElemAvgKml(c, displaySnap); break;
        case WELEM_INST_KML:     drawElemInstKml(c, displaySnap); break;
        case WELEM_FUEL_LTRS:    drawElemFuelLtrs(c, displaySnap); break;
        case WELEM_SIGNATURE:    drawElemSignature(c); break;
        case WELEM_BLE:          drawElemBle(c); break;
        case WELEM_BAR_LEFT:
          // Bars anchor top-left (classic feeds them SIDEBAR_*), so centre the
          // bar rect itself in the cell.
          c.cx = ex + (ew - SIDEBAR_LEFT_BAR_WIDTH) / 2;
          c.cy = ey + (eh - SIDEBAR_LEFT_BAR_HEIGHT) / 2;
          drawElemBarTemp(c, displaySnap);
          break;
        case WELEM_BAR_RIGHT:
          c.cx = ex + (ew - SIDEBAR_RIGHT_BAR_WIDTH) / 2;
          c.cy = ey + (eh - SIDEBAR_RIGHT_BAR_HEIGHT) / 2;
          drawElemBarFuel(c, displaySnap);
          break;
        default: break;  // no widget element renders here yet
      }
      display.clearClipRect();
    }
  }

  display.endWrite();
  const unsigned long tFrameEnd = millis();
  // Widget frames run 35-43 ms at 60 fps by nature (bench, v2.1.5), so an
  // unthrottled >33 ms log floods the serial line. One report per 5 s, with
  // how many frames were slow in the window.
  if (tFrameEnd - g_tFrame0 > 33) {
    static unsigned long s_lastSlowLog = 0;
    static unsigned s_slowRuns = 0;
    s_slowRuns++;
    if (tFrameEnd - s_lastSlowLog >= 5000) {
      logPrintf("SLOW WIDGET FRAME %lums x%u/5s: heap=%lu maxAlloc=%lu sp=%d\n",
                (unsigned long)(tFrameEnd - g_tFrame0), s_slowRuns,
                (unsigned long)ESP.getFreeHeap(),
                (unsigned long)ESP.getMaxAllocHeap(),
                (int)speedSpriteValid());
      s_lastSlowLog = tFrameEnd;
      s_slowRuns = 0;
    }
  }
}

// ----------------------------------------------------------------------------
// Starter layout ("Use current classic layout").
//
// The first frames after ENABLE_WIDGET_MODE flips on - and after every
// layout.reset - draw the classic screen so the renderers record their real
// footprints into g_elemBox; this turns those footprints into a document and
// commits it through layoutStoreWidgets(), so the very next frame is already
// widgets. layout.set from the app always wins over anything derived here.
//
// More visible elements than widgets: repeatedly merge the two nearest
// clusters (union rect, nearest centroids first) until the count fits. A
// merged widget gets the smallest square-ish grid that holds all its members,
// so nothing disappears - the owner regroups in the app's editor afterwards.
// The weather card is one cluster that becomes one weather widget; whatever
// it overlapped on the classic screen was hidden behind the opaque card
// anyway, so an element under it is dropped rather than faked into place.
// ----------------------------------------------------------------------------
bool layoutDeriveFromClassic(void) {
  struct Cluster {
    int x0, y0, x1, y1;
    uint32_t elemMask;
    bool isWeather;
  };
  Cluster cl[WELEM_COUNT + 1];
  int n = 0;

  for (int e = 0; e < WELEM_COUNT; e++) {
    if (!classicElemVisible(e)) continue;
    if (g_elemBox[e][2] < 4 || g_elemBox[e][3] < 4) continue;  // never drawn yet
    cl[n].x0 = g_elemBox[e][0];
    cl[n].y0 = g_elemBox[e][1];
    cl[n].x1 = g_elemBox[e][0] + g_elemBox[e][2];
    cl[n].y1 = g_elemBox[e][1] + g_elemBox[e][3];
    cl[n].elemMask = 1UL << e;
    cl[n].isWeather = false;
    n++;
  }
  int weatherIdx = -1;
  if (SHOW_ELEMENT_WEATHER) {
    int cwSz, chSz;
    weatherCardSize(cwSz, chSz);
    const int wx = BIG_CENTER_X + OFFSET_WEATHER_X - cwSz / 2;
    const int wy = BIG_CENTER_Y + OFFSET_WEATHER_Y - chSz / 2;
    weatherIdx = n;
    cl[n].x0 = wx;
    cl[n].y0 = wy;
    cl[n].x1 = wx + cwSz;
    cl[n].y1 = wy + chSz;
    cl[n].elemMask = 0;
    cl[n].isWeather = true;
    n++;
  }
  if (n == 0) return false;  // classic shows nothing: stay classic, retry next frame

  // Snap every rect onto the 4 px grid (floor origin, ceil far edge), clamp
  // it inside the panel and grow it to a usable minimum. Doing this before
  // any merging keeps every later rect grid-exact by construction.
  for (int i = 0; i < n; i++) {
    int &x0 = cl[i].x0, &y0 = cl[i].y0, &x1 = cl[i].x1, &y1 = cl[i].y1;
    x0 = max(0, min(x0, DISPLAY_WIDTH - 8));
    y0 = max(0, min(y0, DISPLAY_HEIGHT - 8));
    x1 = max(x0 + 8, min(max(x1, x0 + 8), DISPLAY_WIDTH));
    y1 = max(y0 + 8, min(max(y1, y0 + 8), DISPLAY_HEIGHT));
    x0 = (x0 / WIDGET_SNAP) * WIDGET_SNAP;
    y0 = (y0 / WIDGET_SNAP) * WIDGET_SNAP;
    x1 = ((x1 + WIDGET_SNAP - 1) / WIDGET_SNAP) * WIDGET_SNAP;
    y1 = ((y1 + WIDGET_SNAP - 1) / WIDGET_SNAP) * WIDGET_SNAP;
    if (x1 - x0 < 24) x1 = min(DISPLAY_WIDTH, x0 + 24);
    if (y1 - y0 < 24) y1 = min(DISPLAY_HEIGHT, y0 + 24);
  }

  auto overlaps = [](const Cluster &a, const Cluster &b) {
    return a.x0 < b.x1 && b.x0 < a.x1 && a.y0 < b.y1 && b.y0 < a.y1;
  };
  auto dropAt = [&](int idx) {
    for (int i = idx; i + 1 < n; i++) cl[i] = cl[i + 1];
    n--;
    if (weatherIdx == idx) weatherIdx = -1;
    else if (weatherIdx > idx) weatherIdx--;
  };

  // Weather wins: an element rect under the (opaque) classic card was not
  // visible on the classic screen either, so it has no footprint to inherit.
  if (weatherIdx >= 0) {
    for (int i = n - 1; i >= 0; i--)
      if (i != weatherIdx && overlaps(cl[i], cl[weatherIdx])) dropAt(i);
  }

  // Too many clusters: merge the nearest non-weather pair (squared centroid
  // distance, rects' corners doubled to stay integral) until the total -
  // weather counts too - fits WIDGET_MAX. A merged union that ends up under
  // the weather card goes with the same rule as above.
  int target = WIDGET_MAX - (weatherIdx >= 0 ? 1 : 0);
  while (n - (weatherIdx >= 0 ? 1 : 0) > target && n > 1) {
    int bi = -1, bj = -1;
    long best = 0x7fffffffL;
    for (int i = 0; i < n; i++) {
      if (cl[i].isWeather) continue;
      for (int j = i + 1; j < n; j++) {
        if (cl[j].isWeather) continue;
        const long ax = cl[i].x0 + cl[i].x1, ay = cl[i].y0 + cl[i].y1;
        const long bx = cl[j].x0 + cl[j].x1, by = cl[j].y0 + cl[j].y1;
        const long dx = ax - bx, dy = ay - by;
        const long d = dx * dx + dy * dy;
        if (d < best) { best = d; bi = i; bj = j; }
      }
    }
    if (bi < 0) break;  // only weather left
    cl[bi].x0 = min(cl[bi].x0, cl[bj].x0);
    cl[bi].y0 = min(cl[bi].y0, cl[bj].y0);
    cl[bi].x1 = max(cl[bi].x1, cl[bj].x1);
    cl[bi].y1 = max(cl[bi].y1, cl[bj].y1);
    cl[bi].elemMask |= cl[bj].elemMask;
    dropAt(bj);
    if (weatherIdx >= 0 && overlaps(cl[bi], cl[weatherIdx])) dropAt(bi);
  }

  // Guarantee the accepted-document invariant (no overlapping widgets): any
  // two rects that still touch merge into one union.
  bool mergedAny = true;
  while (mergedAny) {
    mergedAny = false;
    for (int i = 0; i < n && !mergedAny; i++) {
      for (int j = i + 1; j < n; j++) {
        if (cl[i].isWeather && cl[j].isWeather) continue;  // unreachable: one weather
        if (cl[i].isWeather || cl[j].isWeather) continue;  // already resolved
        if (overlaps(cl[i], cl[j])) {
          cl[i].x0 = min(cl[i].x0, cl[j].x0);
          cl[i].y0 = min(cl[i].y0, cl[j].y0);
          cl[i].x1 = max(cl[i].x1, cl[j].x1);
          cl[i].y1 = max(cl[i].y1, cl[j].y1);
          cl[i].elemMask |= cl[j].elemMask;
          dropAt(j);
          mergedAny = true;
          break;
        }
      }
    }
  }

  // Pack clusters into widget definitions.
  WidgetDef ws[WIDGET_MAX];
  int wc = 0;
  for (int i = 0; i < n && wc < WIDGET_MAX; i++) {
    WidgetDef &d = ws[wc];
    memset(&d, 0, sizeof(d));
    d.x = (int16_t)cl[i].x0;
    d.y = (int16_t)cl[i].y0;
    d.w = (int16_t)(cl[i].x1 - cl[i].x0);
    d.h = (int16_t)(cl[i].y1 - cl[i].y0);
    d.kind = cl[i].isWeather ? WK_WEATHER : WK_PANEL;
    strcpy(d.bg, "#0F0F0F");
    strcpy(d.border, "#454545");
    strcpy(d.titleColor, "#E8E8E8");
    d.radius = 4;
    d.gap = 4;
    d.pad = 4;

    int members = 0;
    for (int e = 0; e < WELEM_COUNT; e++)
      if (cl[i].elemMask & (1UL << e)) members++;
    // Smallest square-ish grid that holds every member: a merged widget may
    // look busy, but nothing got dropped to fit the widget count.
    int gcols = 1;
    while (gcols * gcols < members) gcols++;
    if (gcols > 6) gcols = 6;
    int grows = (members + gcols - 1) / gcols;
    if (grows < 1) grows = 1;
    if (grows > 6) grows = 6;
    d.rows = (uint8_t)grows;
    d.cols = (uint8_t)gcols;

    int k = 0;
    for (int e = 0; e < WELEM_COUNT && k < WIDGET_MAX_ITEMS; e++) {
      if (!(cl[i].elemMask & (1UL << e))) continue;
      d.items[k].elem = (uint8_t)e;
      d.items[k].colSpan = 1;
      d.items[k].rowSpan = 1;
      k++;
    }
    d.itemCount = (uint8_t)k;
    wc++;
  }

  if (wc == 0) return false;
  const int accepted = layoutStoreWidgets(ws, wc);
  logPrintf("widget mode: derived starter layout, %d widget(s), accepted %d\n",
            wc, accepted);
  return accepted >= 0;
}
