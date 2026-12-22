#include "dashboard.h"
#include "bootinfo.h"
#include <new>
#include <esp_heap_caps.h>

// ----------------------------------------------------------------------------
// Display device (ILI9488 4-inch TFT)
// ----------------------------------------------------------------------------
// Panel SPI clock guard (issue #13): SPI_BUS_SPEED is a user-editable NVS value
// fed straight into LovyanGFX's clock divider. 0 saturates the divider (the
// panel stops updating) and a value that wrapped from a negative JSON number
// selects SPI_CLK_EQU_SYSCLK (full APB clock, beyond the ILI9488 rating). The
// derived read clock is a *8/5 product that also overflows uint32 for large
// inputs, so it is computed in 64-bit and clamped to the same band. At the
// 60 MHz default both values land exactly where they did before.
static void setSpiClocks(uint32_t &freqWrite, uint32_t &freqRead) {
  uint32_t w = SPI_BUS_SPEED;
  if (w < SPI_SPEED_MIN_HZ) w = SPI_SPEED_MIN_HZ;
  if (w > SPI_SPEED_MAX_HZ) w = SPI_SPEED_MAX_HZ;
  uint64_t r = ((uint64_t)w * 8u) / 5u;
  if (r > SPI_SPEED_MAX_HZ) r = SPI_SPEED_MAX_HZ;
  if (r < SPI_SPEED_MIN_HZ) r = SPI_SPEED_MIN_HZ;
  freqWrite = w;
  freqRead = (uint32_t)r;
}

LGFX_ST7789_4::LGFX_ST7789_4() {
  {
    auto cfg = _bus_instance.config();
    cfg.spi_host = SPI3_HOST;
    cfg.spi_mode = 0;
    setSpiClocks(cfg.freq_write, cfg.freq_read);
    cfg.pin_sclk = 18;
    cfg.pin_mosi = 23;
    cfg.pin_miso = -1;
    cfg.pin_dc = SPI_DC;
    cfg.dma_channel = SPI_DMA_CH_AUTO;
    _bus_instance.config(cfg);
    _panel_instance.setBus(&_bus_instance);
  }
  {
    auto cfg = _panel_instance.config();
    cfg.pin_cs = CS_DISPLAY;
    cfg.pin_rst = SPI_RST;
    cfg.pin_busy = -1;
    cfg.offset_x = 0;
    cfg.offset_y = 0;
    cfg.offset_rotation = 0;
    cfg.readable = false;
    cfg.invert = DISPLAY_INVERT_COLORS;
    cfg.rgb_order = false;
    cfg.bus_shared = true;
    _panel_instance.config(cfg);
  }
  setPanel(&_panel_instance);
}

void LGFX_ST7789_4::applyBusConfig() {
  auto cfg = _bus_instance.config();
  setSpiClocks(cfg.freq_write, cfg.freq_read);
  _bus_instance.config(cfg);
}

#include "Conthrax_SemiBold7pt7b.h"
#include "Conthrax_SemiBold4pt7b.h"
#include "DS_DIGIT_120px_vlw.h"
#include "DS_DIGIT_28px_vlw.h"
#include "Conthrax_SemiBold_16px_vlw.h"
#include "Conthrax_SemiBold_28px_vlw.h"

// Index of the currently loaded VLW font on the display.
// The VLW fonts are compiled directly into Flash memory (PROGMEM) via headers in include/,
// so they stream from Flash mapped memory and consume ZERO bytes of DRAM.
static int g_lastVLWFont = -1;
static bool g_vlw120Loaded = false;

VFontData getVLWData120() {
  return { DS_DIGIT_120px_vlw, (size_t)DS_DIGIT_120px_vlw_len };
}

bool isVLW120FontReady() { return g_vlw120Loaded; }

void freeVLWData120() {
  g_vlw120Loaded = false;
}

void resetVLWFontCache() {
  // The mem-saver and install releases are the only callers, and both are
  // supposed to hand back the 120 px font's allocations. Priced here (heap
  // recovery plan, Phase 0) so the release side is a number, not an assumption.
  const bool had120 = g_vlw120Loaded;
  const unsigned long f0 = (unsigned long)ESP.getFreeHeap();
  const unsigned long m0 = (unsigned long)ESP.getMaxAllocHeap();
  g_lastVLWFont = -1;
  display.unloadFont();
  if (had120)
    logPrintf("VLW120 unload: heap %lu->%lu maxalloc %lu->%lu\n", f0,
              (unsigned long)ESP.getFreeHeap(), m0, (unsigned long)ESP.getMaxAllocHeap());
}

void LGFX_ST7789_4::loadVLWFont(const char *path) {
  setTextDatum(lgfx::textdatum_t::baseline_left);

  bool is120  = (path[7] == 'D' && path[16] == '1');
  bool isDs28 = (path[7] == 'D' && path[16] == '2');
  bool isCon28 = (path[7] == 'C' && path[25] == '2');
  bool isCon16 = (path[7] == 'C' && path[26] == '6');

  int cur = is120 ? 0 : isDs28 ? 1 : isCon28 ? 2 : isCon16 ? 3 : 4;
  if (cur == g_lastVLWFont) return;
  g_lastVLWFont = cur;

  if (is120) {
    // What the 120 px font really costs in DRAM. The .vlw image itself is a
    // flash array (zero DRAM), but LovyanGFX's loader allocates a glyph cache and
    // draw buffers, and the guard at the fallback reload in ui.cpp
    // (maxAlloc >= 48000) has never been priced against that - heap recovery
    // plan, Phase 0 item 6.
    const unsigned long f0 = (unsigned long)ESP.getFreeHeap();
    const unsigned long m0 = (unsigned long)ESP.getMaxAllocHeap();
    g_vlw120Loaded = loadFont(DS_DIGIT_120px_vlw, lgfx::v1::IFont::font_type_t::ft_vlw);
    logPrintf("VLW120 load: heap %lu->%lu maxalloc %lu->%lu (ok=%d)\n", f0,
              (unsigned long)ESP.getFreeHeap(), m0, (unsigned long)ESP.getMaxAllocHeap(),
              (int)g_vlw120Loaded);
  } else if (isDs28) {
    loadFont(DS_DIGIT_28px_vlw, lgfx::v1::IFont::font_type_t::ft_vlw);
  } else if (isCon28) {
    loadFont(Conthrax_SemiBold_28px_vlw, lgfx::v1::IFont::font_type_t::ft_vlw);
  } else if (isCon16) {
    loadFont(Conthrax_SemiBold_16px_vlw, lgfx::v1::IFont::font_type_t::ft_vlw);
  } else {
    setFont(&Conthrax_SemiBold4pt7b);
  }
}

// Big-endian reader for the VLW glyph records (the format is BE; LovyanGFX's
// loader swaps each field on read).
static uint32_t readVLWBE32(const uint8_t *p) {
  return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) |
         (uint32_t)p[3];
}

void measureDs15Ink(int &top, int &bottom) {
  const uint8_t *f = DS_DIGIT_28px_vlw;
  const uint32_t count = readVLWBE32(f);
  if (!count || count > 512) return;  // array is not a font table: keep defaults
  bool found = false;
  int minTop = 0, maxBot = 0;
  // Same walk as LovyanGFX's VLW loader: 24-byte header, then `count` records of
  // 7 BE u32 - code point, height, width, xAdvance, dY, x offset, bitmap pointer.
  // Only digits and the decimal point matter here; they are the whole set of
  // glyphs the seven-segment readouts print.
  for (uint32_t i = 0; i < count; i++) {
    const uint8_t *g = f + 24 + i * 28;
    uint32_t uni = readVLWBE32(g);
    if (uni != '.' && !(uni >= '0' && uni <= '9')) continue;
    int h = (int)readVLWBE32(g + 4);
    int dy = (int)(int32_t)readVLWBE32(g + 16);
    int inkTop = -dy;          // bitmap top, relative to the baseline cursor
    int inkBot = inkTop + h;
    if (!found) {
      minTop = inkTop;
      maxBot = inkBot;
      found = true;
    } else {
      if (inkTop < minTop) minTop = inkTop;
      if (inkBot > maxBot) maxBot = inkBot;
    }
  }
  if (!found || maxBot <= minTop) return;
  top = minTop;
  bottom = maxBot;
}

// Advance-based text bounds (issue #44). This is the layout box the string will
// occupy when printed at the cursor: *w is the advance width (textWidth), *h the
// font line height, *y1 = -baseline (so callers can anchor by baseline) and *x1
// is ALWAYS 0 by contract - per-glyph ink bearings are deliberately not
// computed. Every layout path in ui.cpp/gfx.cpp (7-seg digit cells, badges, the
// centred splash/weather/signature strings) places text on advances, and the
// `- x1` terms in those expressions are the documented hook where a real left
// bearing would flow through, not a live correction. Do not read x1 as a
// measured bearing; if ink bounds are ever needed, add a separate helper rather
// than changing these semantics.
void LGFX_ST7789_4::getTextBounds(const char *string, int16_t x, int16_t y,
                                int16_t *x1, int16_t *y1, uint16_t *w,
                                uint16_t *h) {
  *x1 = 0;  // documented-zero: advance-based bounds, see above
  *y1 = -_font_metrics.baseline;
  *w = textWidth(string);
  *h = fontHeight();
}

void LGFX_ST7789_4::getTextBounds(const String &str, int16_t x, int16_t y,
                                int16_t *x1, int16_t *y1, uint16_t *w,
                                uint16_t *h) {
  getTextBounds(str.c_str(), x, y, x1, y1, w, h);
}

LGFX_ST7789_4 display;

// ----------------------------------------------------------------------------
// Color blending helpers
// ----------------------------------------------------------------------------
uint16_t blendColor(uint16_t fg, uint16_t bg, float alpha) {
  if (alpha <= 0.02f) return bg;
  if (alpha >= 0.98f) return fg;
  // Fast integer blend: alpha as 8-bit fraction
  uint32_t a = (uint32_t)(alpha * 256.0f);
  if (a > 255) a = 255;
  uint32_t ia = 256 - a;
  uint32_t fg32 = fg, bg32 = bg;
  uint32_t r = ((bg32 & 0xF800) * ia + (fg32 & 0xF800) * a) >> 8;
  uint32_t g = ((bg32 & 0x07E0) * ia + (fg32 & 0x07E0) * a) >> 8;
  uint32_t b = ((bg32 & 0x001F) * ia + (fg32 & 0x001F) * a) >> 8;
  return (uint16_t)((r & 0xF800) | (g & 0x07E0) | (b & 0x001F));
}

uint16_t blendColorLinear(uint16_t c1, uint16_t c2, float t) {
  if (t <= 0.0f) return c1;
  if (t >= 1.0f) return c2;
  // Fast integer blend using 8-bit fraction
  uint32_t a = (uint32_t)(t * 256.0f);
  if (a > 255) a = 255;
  uint32_t ia = 256 - a;
  uint32_t c1_32 = c1, c2_32 = c2;
  uint32_t r = ((c1_32 & 0xF800) * ia + (c2_32 & 0xF800) * a) >> 8;
  uint32_t g = ((c1_32 & 0x07E0) * ia + (c2_32 & 0x07E0) * a) >> 8;
  uint32_t b = ((c1_32 & 0x001F) * ia + (c2_32 & 0x001F) * a) >> 8;
  return (uint16_t)((r & 0xF800) | (g & 0x07E0) | (b & 0x001F));
}

uint16_t rampColor3(int v, int v0, uint16_t c0, int v1, uint16_t c1, int v2, uint16_t c2) {
  if (v <= v0) return c0;
  if (v <= v1) {
    int range = v1 - v0;
    return blendColorLinear(c0, c1, (range > 0) ? (float)(v - v0) / (float)range : 1.0f);
  }
  if (v <= v2) {
    int range = v2 - v1;
    return blendColorLinear(c1, c2, (range > 0) ? (float)(v - v1) / (float)range : 1.0f);
  }
  return c2;
}

uint16_t blendColorWithBlack(uint16_t color, float alpha) {
  return blendColor(color, 0x0000, alpha);
}

// ----------------------------------------------------------------------------
// Anti-aliased drawing primitives (templates)
// ----------------------------------------------------------------------------
template <typename T>
void drawAALine(T &disp, float x0, float y0, float x1, float y1,
                uint16_t color) {
  if (!ENABLE_ANTIALIASING) {
    disp.drawLine((int)roundf(x0), (int)roundf(y0), (int)roundf(x1), (int)roundf(y1), color);
    return;
  }
  const float aaSh = AA_SHARPNESS;
  auto plot = [&](int x, int y, float c) {
    if (c <= 0.0f)
      return;
    if (aaSh != 1.0f) c = powf(c, aaSh);
    uint16_t aaColor = blendColorWithBlack(color, c);
    disp.drawPixel(x, y, aaColor);
  };
  bool steep = fabsf(y1 - y0) > fabsf(x1 - x0);
  if (steep) {
    std::swap(x0, y0);
    std::swap(x1, y1);
  }
  if (x0 > x1) {
    std::swap(x0, x1);
    std::swap(y0, y1);
  }
  float dx = x1 - x0;
  float dy = y1 - y0;
  float gradient = (dx == 0.0f) ? 1.0f : dy / dx;
  int xend = (int)roundf(x0);
  float yend = y0 + gradient * (xend - x0);
  float xgap = 1.0f - (x0 + 0.5f - floorf(x0 + 0.5f));
  int xpxl1 = xend;
  int ypxl1 = (int)floorf(yend);
  if (steep) {
    plot(ypxl1, xpxl1, (1.0f - (yend - floorf(yend))) * xgap);
    plot(ypxl1 + 1, xpxl1, (yend - floorf(yend)) * xgap);
  } else {
    plot(xpxl1, ypxl1, (1.0f - (yend - floorf(yend))) * xgap);
    plot(xpxl1, ypxl1 + 1, (yend - floorf(yend)) * xgap);
  }
  float intery = yend + gradient;
  int xend2 = (int)roundf(x1);
  float yend2 = y1 + gradient * (xend2 - x1);
  float xgap2 = x1 + 0.5f - floorf(x1 + 0.5f);
  int xpxl2 = xend2;
  int ypxl2 = (int)floorf(yend2);
  if (steep) {
    plot(ypxl2, xpxl2, (1.0f - (yend2 - floorf(yend2))) * xgap2);
    plot(ypxl2 + 1, xpxl2, (yend2 - floorf(yend2)) * xgap2);
  } else {
    plot(xpxl2, ypxl2, (1.0f - (yend2 - floorf(yend2))) * xgap2);
    plot(xpxl2, ypxl2 + 1, (yend2 - floorf(yend2)) * xgap2);
  }
  if (steep) {
    for (int x = xpxl1 + 1; x <= xpxl2 - 1; x++) {
      plot((int)floorf(intery), x, 1.0f - (intery - floorf(intery)));
      plot((int)floorf(intery) + 1, x, intery - floorf(intery));
      intery += gradient;
    }
  } else {
    for (int x = xpxl1 + 1; x <= xpxl2 - 1; x++) {
      plot(x, (int)floorf(intery), 1.0f - (intery - floorf(intery)));
      plot(x, (int)floorf(intery) + 1, intery - floorf(intery));
      intery += gradient;
    }
  }
}

template <typename T>
void drawAACircle(T &disp, int cx, int cy, int r, uint16_t color) {
  if (!ENABLE_ANTIALIASING) {
    disp.drawCircle(cx, cy, r, color);
    return;
  }
  if (r <= 0)
    return;
  const float aaSh = AA_SHARPNESS;
  int x = r, y = 0;
  auto plot8 = [&](int px, int py, float alpha) {
    if (alpha <= 0.0f)
      return;
    if (aaSh != 1.0f) alpha = powf(alpha, aaSh);
    uint16_t c = blendColorWithBlack(color, alpha);
    disp.drawPixel(cx + px, cy + py, c);
    disp.drawPixel(cx - px, cy + py, c);
    disp.drawPixel(cx + px, cy - py, c);
    disp.drawPixel(cx - px, cy - py, c);
    disp.drawPixel(cx + py, cy + px, c);
    disp.drawPixel(cx - py, cy + px, c);
    disp.drawPixel(cx + py, cy - px, c);
    disp.drawPixel(cx - py, cy - px, c);
  };
  plot8(r, 0, 1.0f);
  float T_val = 0.0f;
  while (x > y) {
    y++;
    float x_exact = sqrtf((float)(r * r - y * y));
    x = (int)ceilf(x_exact);
    T_val = (float)x - x_exact;
    plot8(x, y, 1.0f - T_val);
    plot8(x - 1, y, T_val);
  }
}

template <typename T>
void drawAACornerArc(T &disp, int cx, int cy, int r, uint8_t corner,
                     uint16_t color) {
  if (r <= 0)
    return;
  const float aaSh = AA_SHARPNESS;
  int x = r, y = 0;
  int signX = (corner == 0 || corner == 1) ? 1 : -1;
  int signY = (corner == 1 || corner == 2) ? 1 : -1;
  auto plotCorner = [&](int px, int py, float alpha) {
    if (alpha <= 0.0f)
      return;
    if (aaSh != 1.0f) alpha = powf(alpha, aaSh);
    uint16_t c = blendColorWithBlack(color, alpha);
    disp.drawPixel(cx + signX * px, cy + signY * py, c);
    if (px != py)
      disp.drawPixel(cx + signX * py, cy + signY * px, c);
  };
  float T_val = 0.0f;
  while (x >= y) {
    float x_exact = sqrtf((float)(r * r - y * y));
    x = (int)ceilf(x_exact);
    T_val = (float)x - x_exact;
    plotCorner(x, y, 1.0f - T_val);
    plotCorner(x - 1, y, T_val);
    y++;
  }
}

template <typename T>
void drawAARoundRect(T &disp, int x, int y, int w, int h, int r,
                     uint16_t color) {
  if (!ENABLE_ANTIALIASING) {
    disp.drawRoundRect(x, y, w, h, r, color);
    return;
  }
  if (w <= 0 || h <= 0)
    return;
  if (r <= 0) {
    drawAALine(disp, x, y, x + w - 1, y, color);
    drawAALine(disp, x + w - 1, y, x + w - 1, y + h - 1, color);
    drawAALine(disp, x + w - 1, y + h - 1, x, y + h - 1, color);
    drawAALine(disp, x, y + h - 1, x, y, color);
    return;
  }
  if (r > w / 2)
    r = w / 2;
  if (r > h / 2)
    r = h / 2;
  disp.drawFastHLine(x + r, y, w - 2 * r, color);
  disp.drawFastHLine(x + r, y + h - 1, w - 2 * r, color);
  disp.drawFastVLine(x, y + r, h - 2 * r, color);
  disp.drawFastVLine(x + w - 1, y + r, h - 2 * r, color);
  drawAACornerArc(disp, x + w - 1 - r, y + r, r, 0, color);
  drawAACornerArc(disp, x + w - 1 - r, y + h - 1 - r, r, 1, color);
  drawAACornerArc(disp, x + r, y + h - 1 - r, r, 2, color);
  drawAACornerArc(disp, x + r, y + r, r, 3, color);
}

template <typename T>
void fillAARoundRect(T &disp, int x, int y, int w, int h, int r, uint16_t color,
                     uint16_t bg_top, uint16_t bg_bottom) {
  if (!ENABLE_ANTIALIASING) {
    disp.fillRoundRect(x, y, w, h, r, color);
    return;
  }
  if (w <= 0 || h <= 0)
    return;
  if (r <= 0) {
    disp.fillRect(x, y, w, h, color);
    return;
  }
  if (r > w / 2)
    r = w / 2;
  if (r > h / 2)
    r = h / 2;
  disp.fillRect(x + r, y, w - 2 * r, h, color);
  disp.fillRect(x, y + r, r, h - 2 * r, color);
  disp.fillRect(x + w - r, y + r, r, h - 2 * r, color);
  const float aaSh = AA_SHARPNESS;
  auto fillCornerSquare = [&](int cx, int cy, int signX, int signY,
                              uint16_t bgColor) {
    for (int py = 0; py <= r; py++) {
      float x_exact = sqrtf((float)(r * r - py * py));
      int px = (int)ceilf(x_exact);
      float T_val = (float)px - x_exact;
      if (T_val < 1.0f) {
        float aa = 1.0f - T_val;
        if (aaSh != 1.0f) aa = powf(aa, aaSh);
        uint16_t c1 = blendColor(color, bgColor, aa);
        disp.drawPixel(cx + signX * px, cy + signY * py, c1);
      }
      if (px - 1 >= 0) {
        if (signX == 1)
          disp.drawFastHLine(cx, cy + signY * py, px, color);
        else
          disp.drawFastHLine(cx - px + 1, cy + signY * py, px, color);
      }
    }
  };
  fillCornerSquare(x + w - 1 - r, y + r, 1, -1, bg_top);
  fillCornerSquare(x + w - 1 - r, y + h - 1 - r, 1, 1, bg_bottom);
  fillCornerSquare(x + r, y + h - 1 - r, -1, 1, bg_bottom);
  fillCornerSquare(x + r, y + r, -1, -1, bg_top);
}

// Explicit instantiations so the templates are available across translation
// units that include the header declarations.
template void drawAALine(LGFX_ST7789_4 &, float, float, float, float, uint16_t);
template void drawAALine(LGFX_Sprite &, float, float, float, float, uint16_t);
template void drawAACircle(LGFX_ST7789_4 &, int, int, int, uint16_t);
template void drawAACornerArc(LGFX_ST7789_4 &, int, int, int, uint8_t, uint16_t);
template void drawAARoundRect(LGFX_ST7789_4 &, int, int, int, int, int, uint16_t);
template void fillAARoundRect(LGFX_ST7789_4 &, int, int, int, int, int, uint16_t,
                              uint16_t, uint16_t);

// ----------------------------------------------------------------------------
// Icons
// ----------------------------------------------------------------------------
// Top-left y for drawBatteryIcon() that puts the icon *body* on centerY. The
// call site used a hand-tuned `iconCY - 9` (half of body + terminal), which put
// the body 1 px below the axis of the digits next to it and went stale the
// moment the glyph was resized (issue #48).
int batteryIconTop(int centerY) {
  return centerY - BATTERY_ICON_H / 2 - BATTERY_TERMINAL_H;
}

void drawBatteryIcon(int x, int y, float voltage, uint16_t color) {
  constexpr int iconW = BATTERY_ICON_W, iconH = BATTERY_ICON_H,
                nippleW = BATTERY_TERMINAL_W, nippleH = BATTERY_TERMINAL_H,
                innerY = nippleH + 2, innerW = iconW - 4;
  display.fillRect(x, y, iconW, iconH + nippleH, TFT_BLACK);
  display.fillRect(x + (iconW - nippleW) / 2, y, nippleW, nippleH, color);
  display.drawRect(x, y + nippleH, iconW, iconH, color);
  int fillH = batteryIconFillHeight(voltage);
  if (fillH > 0) {
    int fillY = (y + innerY) + (batteryInnerHeight() - fillH);
    display.fillRect(x + 2, fillY, innerW, fillH, color);
  }
}

int batteryInnerHeight(void) { return BATTERY_ICON_H - 4; }

// Fill height the glyph shows for a voltage - the same maths drawBatteryIcon
// paints with, exposed so a caller can tell whether the interior changed at all.
int batteryIconFillHeight(float voltage) {
  float pct = 0.0f;
  if (voltage > 0.5f)
    pct = constrain((voltage - 10.5f) / 4.0f, 0.0f, 1.0f);
  int innerH = batteryInnerHeight();
  int fillH = (int)(pct * innerH);
  if (fillH > innerH) fillH = innerH;
  if (fillH < 0) fillH = 0;
  return fillH;
}

// Repaint only the rows of the interior between two fill heights: the fill grows
// from the bottom, so a change only ever touches the band between the old and
// the new top edge. The outline and terminal are left alone - that is what makes
// a battery update a few pixels instead of a redraw of the whole glyph.
void drawBatteryIconFill(int x, int y, int oldFillH, int newFillH,
                         uint16_t color) {
  const int innerY = y + BATTERY_TERMINAL_H + 2;
  const int innerW = BATTERY_ICON_W - 4;
  const int innerH = batteryInnerHeight();
  if (oldFillH == newFillH) {
    // Nothing moved; repaint the current fill so a colour change still shows.
    if (newFillH > 0)
      display.fillRect(x + 2, innerY + (innerH - newFillH), innerW, newFillH,
                       color);
    return;
  }
  int topOld = innerY + (innerH - oldFillH);
  int topNew = innerY + (innerH - newFillH);
  int top = (topOld < topNew) ? topOld : topNew;
  int h = ((topOld > topNew) ? topOld : topNew) - top;
  // Growing: the band becomes the icon colour. Shrinking: it becomes background.
  display.fillRect(x + 2, top, innerW, h,
                   (newFillH > oldFillH) ? color : TFT_BLACK);
}

int getDayOfWeek(int y, int m, int d) {
  static const int t[] = {0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4};
  if (m < 3)
    y -= 1;
  return (y + y / 4 - y / 100 + y / 400 + t[m - 1] + d) % 7;
}

// ----------------------------------------------------------------------------
// Daylight-saving rules (issue #22)
//
// All rules take the UTC date/time plus the zone's STANDARD (winter) offset
// from TZ_OFFSET_HOURS and return the extra hours to add: 0 = standard time,
// 1 = daylight time. They are pure integer arithmetic on a handful of fields,
// so they run on either core with no allocation and no tz database.
//
// TZ_OFFSET_HOURS is deliberately the standard offset, not the summer one: the
// US rule needs to know when "02:00 local" is in UTC, and that question only
// has one answer if the base offset is the standard one.
// ----------------------------------------------------------------------------
int getEuropeanDst(int year, int month, int day, int hourUtc, int baseOff) {
  (void)baseOff;  // every EU/EEA zone jumps at the same instant: 01:00 UTC
  if (month < 3 || month > 10)
    return 0;
  if (month > 3 && month < 10)
    return 1;
  int lastSunday = 31 - getDayOfWeek(year, month, 31);
  if (month == 3) {
    if (day > lastSunday)
      return 1;
    if (day < lastSunday)
      return 0;
    return (hourUtc >= 1) ? 1 : 0;
  }
  if (month == 10) {
    if (day > lastSunday)
      return 0;
    if (day < lastSunday)
      return 1;
    return (hourUtc >= 1) ? 0 : 1;
  }
  return 0;
}

// US / Canada: DST starts on the second Sunday of March and ends on the first
// Sunday of November, both at 02:00 local wall clock. In UTC that is
// 02:00 - baseOff on the way in (07:00 UTC for GMT-5) and 01:00 - baseOff on
// the way out, because at the fall-back instant the clock still reads daylight
// time (02:00 daylight = 01:00 standard).
int getUSDst(int year, int month, int day, int hourUtc, int baseOff) {
  if (month < 3 || month > 11)
    return 0;
  if (month > 3 && month < 11)
    return 1;
  if (month == 3) {
    int firstSunday = 1 + (7 - getDayOfWeek(year, 3, 1)) % 7;
    int secondSunday = firstSunday + 7;
    if (day > secondSunday)
      return 1;
    if (day < secondSunday)
      return 0;
    return (hourUtc >= 2 - baseOff) ? 1 : 0;
  }
  int firstSunday = 1 + (7 - getDayOfWeek(year, 11, 1)) % 7;
  if (day > firstSunday)
    return 0;
  if (day < firstSunday)
    return 1;
  return (hourUtc >= 1 - baseOff) ? 0 : 1;
}

// The rule the user picked (TZ_DST_RULE) applied to a UTC date.
int getDstOffset(int year, int month, int day, int hourUtc, int baseOff) {
  switch (TZ_DST_RULE) {
    case TZ_DST_RULE_EU:
      return getEuropeanDst(year, month, day, hourUtc, baseOff);
    case TZ_DST_RULE_US:
      return getUSDst(year, month, day, hourUtc, baseOff);
    default:
      return 0;
  }
}

void drawCalendarIcon(int x, int y, uint16_t color) {
  display.drawRect(x, y + 3, 16, 13, color);
  display.fillRect(x, y + 3, 16, 3, color);
  display.fillRect(x + 3, y, 2, 4, color);
  display.fillRect(x + 11, y, 2, 4, color);
}

void drawClockIcon(int x, int y, uint16_t color) {
  drawAACircle(display, x + 8, y + 8, 8, color);
  drawAALine(display, (float)(x + 8), (float)(y + 4), (float)(x + 8), (float)(y + 8), color);
  drawAALine(display, (float)(x + 8), (float)(y + 8), (float)(x + 12), (float)(y + 8), color);
}

void drawStopwatchIcon(int x, int y, uint16_t color) {
  display.fillRect(x + 6, y, 4, 2, color);
  display.fillRect(x + 7, y - 1, 2, 1, color);
  drawAACircle(display, x + 8, y + 8, 7, color);
  drawAALine(display, (float)(x + 8), (float)(y + 8), (float)(x + 12), (float)(y + 4), color);
}

void drawSatelliteIcon(int x, int y, uint16_t color) {
  // --- Wing 1: Top-Left Solar Panel (Grid 3x2) ---
  drawAALine(display, (float)(x + 3), (float)(y + 0), (float)(x + 0), (float)(y + 3), color);
  drawAALine(display, (float)(x + 0), (float)(y + 3), (float)(x + 4), (float)(y + 7), color);
  drawAALine(display, (float)(x + 4), (float)(y + 7), (float)(x + 7), (float)(y + 4), color);
  drawAALine(display, (float)(x + 7), (float)(y + 4), (float)(x + 3), (float)(y + 0), color);

  // Wing 1 inner grid dividers
  drawAALine(display, (float)(x + 2), (float)(y + 2), (float)(x + 5), (float)(y + 5), color);
  drawAALine(display, (float)(x + 1), (float)(y + 4), (float)(x + 4), (float)(y + 1), color);
  drawAALine(display, (float)(x + 3), (float)(y + 6), (float)(x + 6), (float)(y + 3), color);

  // Wing 1 Strut to main body
  drawAALine(display, (float)(x + 5), (float)(y + 5), (float)(x + 6), (float)(y + 6), color);

  // --- Wing 2: Bottom-Right Solar Panel (Grid 3x2) ---
  drawAALine(display, (float)(x + 11), (float)(y + 8), (float)(x + 8), (float)(y + 11), color);
  drawAALine(display, (float)(x + 8), (float)(y + 11), (float)(x + 12), (float)(y + 15), color);
  drawAALine(display, (float)(x + 12), (float)(y + 15), (float)(x + 15), (float)(y + 12), color);
  drawAALine(display, (float)(x + 15), (float)(y + 12), (float)(x + 11), (float)(y + 8), color);

  // Wing 2 inner grid dividers
  drawAALine(display, (float)(x + 10), (float)(y + 10), (float)(x + 13), (float)(y + 13), color);
  drawAALine(display, (float)(x + 9), (float)(y + 12), (float)(x + 12), (float)(y + 9), color);
  drawAALine(display, (float)(x + 11), (float)(y + 14), (float)(x + 14), (float)(y + 11), color);

  // Wing 2 Strut to main body
  drawAALine(display, (float)(x + 9), (float)(y + 9), (float)(x + 10), (float)(y + 10), color);

  // --- Central Body (Cylinder, 45-degree angle) ---
  drawAALine(display, (float)(x + 5), (float)(y + 7), (float)(x + 8), (float)(y + 4), color);
  drawAALine(display, (float)(x + 8), (float)(y + 4), (float)(x + 11), (float)(y + 7), color);
  drawAALine(display, (float)(x + 11), (float)(y + 7), (float)(x + 8), (float)(y + 10), color);
  drawAALine(display, (float)(x + 8), (float)(y + 10), (float)(x + 5), (float)(y + 7), color);

  // Dome Cap on top-right end
  drawAALine(display, (float)(x + 8), (float)(y + 4), (float)(x + 10), (float)(y + 3), color);
  drawAALine(display, (float)(x + 10), (float)(y + 3), (float)(x + 12), (float)(y + 5), color);
  drawAALine(display, (float)(x + 12), (float)(y + 5), (float)(x + 11), (float)(y + 7), color);

  // Parabolic Dish / Antenna on bottom-left end
  drawAALine(display, (float)(x + 5), (float)(y + 7), (float)(x + 3), (float)(y + 9), color);
  drawAALine(display, (float)(x + 3), (float)(y + 9), (float)(x + 4), (float)(y + 11), color);
  drawAALine(display, (float)(x + 4), (float)(y + 11), (float)(x + 6), (float)(y + 12), color);
  drawAALine(display, (float)(x + 6), (float)(y + 12), (float)(x + 8), (float)(y + 10), color);

  // Dish feed horn stem & tip knob
  drawAALine(display, (float)(x + 4), (float)(y + 11), (float)(x + 2), (float)(y + 13), color);
  display.drawPixel(x + 1, y + 14, color);
  display.drawPixel(x + 2, y + 14, color);
  display.drawPixel(x + 1, y + 13, color);
}

void drawLocationIcon(int x, int y, uint16_t color) {
  drawSatelliteIcon(x, y, color);
}

// Bluetooth rune: a vertical stem crossed by the two diagonals. Same 16x16
// footprint as the Wi-Fi glyph it replaced, so stored icon offsets still land.
void drawBleIcon(int x, int y, uint16_t color, bool filled) {
  int cx = x + 8, cy = y + 8;
  drawAALine(display, (float)cx, (float)(cy - 7), (float)cx, (float)(cy + 7), color);
  drawAALine(display, (float)cx, (float)(cy - 7), (float)(cx + 5), (float)(cy - 3), color);
  drawAALine(display, (float)(cx + 5), (float)(cy - 3), (float)(cx - 5), (float)(cy + 3), color);
  drawAALine(display, (float)cx, (float)(cy + 7), (float)(cx + 5), (float)(cy + 3), color);
  drawAALine(display, (float)(cx + 5), (float)(cy + 3), (float)(cx - 5), (float)(cy - 3), color);
  if (filled) {
    // Connected: a second stem line thickens the rune the way the filled Wi-Fi
    // icon marked a joined network.
    drawAALine(display, (float)(cx + 1), (float)(cy - 7), (float)(cx + 1), (float)(cy + 7), color);
  }
}

// Thick anti-aliased line (drawn as parallel 1 px AA lines along the normal).
static void drawThickAALine(float x0, float y0, float x1, float y1,
                            int halfWidth, uint16_t color) {
  float dx = x1 - x0, dy = y1 - y0;
  float len = sqrtf(dx * dx + dy * dy);
  if (len <= 0.001f) return;
  float nx = -dy / len, ny = dx / len;
  for (int i = -halfWidth; i <= halfWidth; i++) {
    drawAALine(display, x0 + nx * i, y0 + ny * i, x1 + nx * i, y1 + ny * i,
               color);
  }
}

// Filled disc: the ghost-grey interior of the ringed light icons.
static void fillIconDisc(int cx, int cy, int r, uint16_t color) {
  for (int dy = -r; dy <= r; dy++) {
    float dx = sqrtf((float)(r * r - dy * dy));
    int halfW = (int)roundf(dx);
    display.drawFastHLine(cx - halfW, cy + dy, halfW * 2 + 1, color);
  }
}

// Turn indicator: two shorter outward arrows enclosed in a ring, all in one
// LIGHT_ICON_SIZE square. When lit, the disc and arrow bodies use a darker
// shade of the icon colour and the ring/arrow outlines use `color`. When
// unlit, the interior turns ghost-grey (ghost_color, the same grey as the
// ghost digits, independent of SHOW_GHOST_DIGITS) and the outlines use a
// darker shade of the grey so the badge stays visible on screen.
void drawTurnIndicatorIcon(int x, int y, uint16_t color, bool lit) {
  int cx = x + 19, cy = y + 19;
  uint16_t fill = lit ? blendColorWithBlack(color, 0.30f) : ghost_color;
  uint16_t border = lit ? color : blendColorWithBlack(ghost_color, 0.35f);
  fillIconDisc(cx, cy, 17, fill);
  // Outer ring, 2 px stroke.
  drawAACircle(display, cx, cy, 18, border);
  drawAACircle(display, cx, cy, 17, border);
  // Left arrow: triangle head + stubby shaft. Flatter than before (12 px tall,
  // 7 px head, 3 px shaft) so it reads wider than tall.
  display.fillTriangle(x + 8, cy, x + 15, cy - 6, x + 15, cy + 6, fill);
  display.fillRect(x + 15, cy - 3, 3, 6, fill);
  drawAALine(display, (float)(x + 8), (float)cy, (float)(x + 15),
             (float)(cy - 6), border);
  drawAALine(display, (float)(x + 8), (float)cy, (float)(x + 15),
             (float)(cy + 6), border);
  drawAALine(display, (float)(x + 15), (float)(cy - 6), (float)(x + 15),
             (float)(cy - 3), border);
  drawAALine(display, (float)(x + 15), (float)(cy + 2), (float)(x + 15),
             (float)(cy + 6), border);
  drawAALine(display, (float)(x + 15), (float)(cy - 3), (float)(x + 17),
             (float)(cy - 3), border);
  drawAALine(display, (float)(x + 15), (float)(cy + 2), (float)(x + 17),
             (float)(cy + 2), border);
  drawAALine(display, (float)(x + 17), (float)(cy - 3), (float)(x + 17),
             (float)(cy + 2), border);
  // Right arrow (mirror around the box centre).
  display.fillTriangle(x + 30, cy, x + 23, cy - 6, x + 23, cy + 6, fill);
  display.fillRect(x + 21, cy - 3, 3, 6, fill);
  drawAALine(display, (float)(x + 30), (float)cy, (float)(x + 23),
             (float)(cy - 6), border);
  drawAALine(display, (float)(x + 30), (float)cy, (float)(x + 23),
             (float)(cy + 6), border);
  drawAALine(display, (float)(x + 23), (float)(cy - 6), (float)(x + 23),
             (float)(cy - 3), border);
  drawAALine(display, (float)(x + 23), (float)(cy + 2), (float)(x + 23),
             (float)(cy + 6), border);
  drawAALine(display, (float)(x + 21), (float)(cy - 3), (float)(x + 23),
             (float)(cy - 3), border);
  drawAALine(display, (float)(x + 21), (float)(cy + 2), (float)(x + 23),
             (float)(cy + 2), border);
  drawAALine(display, (float)(x + 21), (float)(cy - 3), (float)(x + 21),
             (float)(cy + 2), border);
}

// Filled half-moon (left semicircle, flat edge vertical on the right): body in
// fillColor with an outline on the curved edge and the flat edge.
static void drawHalfMoonIcon(int cx, int cy, int r, uint16_t fillColor,
                             uint16_t outlineColor) {
  for (int dy = -r; dy <= r; dy++) {
    float dx = sqrtf((float)(r * r - dy * dy));
    int x0 = cx - (int)roundf(dx);
    if (x0 <= cx) {
      display.drawFastHLine(x0, cy + dy, cx - x0 + 1, fillColor);
    }
  }
  drawAACornerArc(display, cx, cy, r, 2, outlineColor);
  drawAACornerArc(display, cx, cy, r, 3, outlineColor);
  drawAALine(display, (float)cx, (float)(cy - r), (float)cx, (float)(cy + r),
             outlineColor);
}

// Headlight: a half-moon lamp on the left and three thick beam rays on the
// right, enclosed in a ring. Like the turn indicator: when lit, the disc and
// half-moon body use a darker shade of the icon colour and the ring, lamp
// outline and rays use `color`; when unlit, the interior turns ghost-grey
// (ghost_color) and the outlines a darker shade of that grey. Low beam slants
// the rays downward (green); high beam draws them level (blue). Sized to
// LIGHT_ICON_SIZE (38 px).
void drawHeadlightIcon(int x, int y, uint16_t color, bool highBeam, bool lit) {
  int cx = x + 19, cy = y + 19;
  uint16_t fill = lit ? blendColorWithBlack(color, 0.30f) : ghost_color;
  uint16_t border = lit ? color : blendColorWithBlack(ghost_color, 0.35f);
  fillIconDisc(cx, cy, 17, fill);
  drawAACircle(display, cx, cy, 18, border);
  drawAACircle(display, cx, cy, 17, border);
  // Half-moon lamp body: flat edge at x+16, curved side bulging left.
  drawHalfMoonIcon(x + 16, cy, 8, fill, border);
  if (highBeam) {
    drawThickAALine((float)(x + 21), (float)(y + 13), (float)(x + 29),
                    (float)(y + 13), 1, border);
    drawThickAALine((float)(x + 21), (float)(y + 19), (float)(x + 31),
                    (float)(y + 19), 1, border);
    drawThickAALine((float)(x + 21), (float)(y + 25), (float)(x + 29),
                    (float)(y + 25), 1, border);
  } else {
    drawThickAALine((float)(x + 21), (float)(y + 12), (float)(x + 29),
                    (float)(y + 17), 1, border);
    drawThickAALine((float)(x + 21), (float)(y + 17), (float)(x + 29),
                    (float)(y + 22), 1, border);
    drawThickAALine((float)(x + 21), (float)(y + 22), (float)(x + 29),
                    (float)(y + 27), 1, border);
  }
}

void drawBadge(const char *text, int offsetX, int offsetY, uint16_t color, int fixedW) {
  int16_t tx1, ty1;
  uint16_t w, h;
  display.getTextBounds(text, 0, 0, &tx1, &ty1, &w, &h);
  int badgeW = (fixedW > 0) ? fixedW : (w + 16);
  int badgeH = h + 8;
  int x = (BIG_CENTER_X + offsetX) - (badgeW / 2);
  int y = (BIG_CENTER_Y + offsetY) - (badgeH / 2);
  // The erase covers the widest badge this element can show, drawn in the same
  // transaction as the badge so it never flashes. The interior is filled with
  // a darker shade of the badge colour (same treatment as the light icons).
  display.fillRect(x - 3, y - 3, badgeW + 6, badgeH + 6, TFT_BLACK);
  fillAARoundRect(display, x, y, badgeW, badgeH, 4,
                  blendColorWithBlack(color, 0.30f), TFT_BLACK, TFT_BLACK);
  drawAARoundRect(display, x, y, badgeW, badgeH, 4, color);
  drawDebugBox(display, x - 3, y - 3, badgeW + 6, badgeH + 6);
  display.setTextColor(color);
  // tx1/ty1 come from advance-based bounds (issue #44): tx1 is 0 by contract,
  // ty1 is -baseline and is what actually centres the text vertically.
  display.setCursor(x + (badgeW - w) / 2 - tx1, y + (badgeH - h) / 2 - ty1 + 1);
  display.print(text);
}

// ----------------------------------------------------------------------------
// Splash / boot
// ----------------------------------------------------------------------------
static void drawBarFill(int barX, int barY, int progress) {
  int fillW = (260 * progress) / 100;
  if (fillW > 260) fillW = 260;
  display.startWrite();
  if (fillW > 0)
    display.fillRect(barX, barY, fillW, 8, TFT_CYAN);
  display.endWrite();
}

void drawSplashBase() {
  splashCurrentProgress = 0;
  display.startWrite();
  display.fillScreen(TFT_BLACK);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  display.setTextColor(TFT_WHITE);
  int16_t x1, y1;
  uint16_t w, h;
  display.getTextBounds("DASHBOARD++", 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, 120 - y1);
  display.print("DASHBOARD++");
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  display.setTextColor(TFT_WHITE);
  display.getTextBounds(SPLASH_SIGNATURE, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, 185 - y1);
  display.print(SPLASH_SIGNATURE);
  int barX = DISPLAY_WIDTH / 2 - (260 / 2);
  drawAARoundRect(display, barX - 2, 160 - 2, 260 + 4, 8 + 4, 3, TFT_CYAN);
  display.endWrite();
}

void updateSplashProgress(int targetProgress) {
  int barX = DISPLAY_WIDTH / 2 - (260 / 2);
  const int barY = 160;
  if (targetProgress <= splashCurrentProgress) return;

  int startProgress = splashCurrentProgress;
  int range = targetProgress - startProgress;
  unsigned long duration = range * random(18, 40);
  if (duration < 80) duration = 80;

  unsigned long animStart = millis();
  while (splashCurrentProgress < targetProgress) {
    unsigned long elapsed = millis() - animStart;
    if (elapsed >= duration) {
      splashCurrentProgress = targetProgress;
    } else {
      float t = (float)elapsed / (float)duration;
      splashCurrentProgress = startProgress + (int)(range * (1.0f - powf(1.0f - t, 3.0f)) + 0.5f);
    }
    drawBarFill(barX, barY, splashCurrentProgress);
    delay(16);
  }
}

// The sleep path parks the panel in reset and the backlight off with RTC pad
// holds, and enables the digital-pad auto-hold for the whole sleep. Those
// latches live in the RTC domain and survive the wake-up reset, so on the next
// boot every digital write to those pads is ignored: the backlight stays dark
// and the panel stays in reset while the rest of the firmware (WiFi, web UI)
// runs normally. Release the holds and route the pins back to the digital GPIO
// mux before anything else touches them.
void releaseSleepPinHolds() {
  const gpio_num_t pins[] = {
      (gpio_num_t)BL_DISPLAY, (gpio_num_t)SPI_RST,
      (gpio_num_t)CS_DISPLAY, (gpio_num_t)SPI_DC,
      (gpio_num_t)POWER_SENSE_PIN,
  };
  for (gpio_num_t pin : pins) {
    rtc_gpio_hold_dis(pin);
    rtc_gpio_deinit(pin);
  }
  gpio_deep_sleep_hold_dis();
}

void showGoodbyeScreen(bool isSleep) {
  if (prefsMux)
    xSemaphoreTake(prefsMux, portMAX_DELAY);
  preferences.begin("dashboard", false);
  preferences.putDouble("odo", odoGet());
  preferences.end();
  if (prefsMux)
    xSemaphoreGive(prefsMux);

  int fadeTarget = currentBrightnessTarget;
  logPrintf("goodbye fade-out: fadeTarget=%d\n", fadeTarget);
  int fadeStepCount = (fadeTarget / 8) + 1;
  for (int level = fadeTarget; level >= 0; level -= 8) {
    ledcWrite(BL_DISPLAY, level);
    delay(FADE_DURATION_MS / fadeStepCount);
  }
  ledcWrite(BL_DISPLAY, 0);

  display.startWrite();
  display.fillScreen(TFT_BLACK);
  display.endWrite();

  int16_t x1, y1;
  uint16_t w, h;
  const char *title = isSleep ? "SEE YOU SOON" : "REBOOTING...";

  display.startWrite();
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  display.setTextColor(TFT_WHITE);
  display.getTextBounds(title, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, 120 - y1);
  display.print(title);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  display.setTextColor(TFT_WHITE);
  display.getTextBounds(REBOOT_SIGNATURE, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, 185 - y1);
  display.print(REBOOT_SIGNATURE);
  int barX = DISPLAY_WIDTH / 2 - (260 / 2);
  drawAARoundRect(display, barX - 2, 160 - 2, 260 + 4, 8 + 4, 3, TFT_CYAN);
  display.endWrite();

  fadeTarget = currentBrightnessTarget;
  fadeStepCount = (fadeTarget / 8) + 1;
  for (int level = 0; level <= fadeTarget; level += 8) {
    ledcWrite(BL_DISPLAY, level);
    delay(FADE_DURATION_MS / fadeStepCount);
  }
  ledcWrite(BL_DISPLAY, fadeTarget);

  int currentProgress = 0;
  unsigned long remainingDuration = SHUTDOWN_TIME_MS;
  unsigned long animStart = millis();
  while (currentProgress < 100) {
    unsigned long elapsed = millis() - animStart;
    if (elapsed >= remainingDuration) {
      currentProgress = 100;
    } else {
      float t = (float)elapsed / (float)remainingDuration;
      currentProgress = (int)(100.0f * (1.0f - powf(1.0f - t, 3.0f)) + 0.5f);
    }
    drawBarFill(barX, 160, currentProgress);
    delay(16);
  }
  delay(50);

  fadeTarget = currentBrightnessTarget;
  fadeStepCount = (fadeTarget / 8) + 1;
  for (int level = fadeTarget; level >= 0; level -= 8) {
    ledcWrite(BL_DISPLAY, level);
    delay(FADE_DURATION_MS / fadeStepCount);
  }
  ledcWrite(BL_DISPLAY, 0);

  if (isSleep) {
    pinMode(SPI_RST, OUTPUT);
    digitalWrite(SPI_RST, LOW);
    pinMode(CS_DISPLAY, OUTPUT);
    digitalWrite(CS_DISPLAY, HIGH);
    pinMode(SPI_DC, OUTPUT);
    digitalWrite(SPI_DC, LOW);
    delay(10);
    esp_sleep_pd_config(ESP_PD_DOMAIN_RTC_PERIPH, ESP_PD_OPTION_ON);
    rtc_gpio_init((gpio_num_t)BL_DISPLAY);
    rtc_gpio_set_direction((gpio_num_t)BL_DISPLAY, RTC_GPIO_MODE_OUTPUT_ONLY);
    rtc_gpio_set_level((gpio_num_t)BL_DISPLAY, 0);
    rtc_gpio_init((gpio_num_t)SPI_RST);
    rtc_gpio_set_direction((gpio_num_t)SPI_RST, RTC_GPIO_MODE_OUTPUT_ONLY);
    rtc_gpio_set_level((gpio_num_t)SPI_RST, 0);
    rtc_gpio_init((gpio_num_t)CS_DISPLAY);
    rtc_gpio_set_direction((gpio_num_t)CS_DISPLAY, RTC_GPIO_MODE_OUTPUT_ONLY);
    rtc_gpio_set_level((gpio_num_t)CS_DISPLAY, 1);
    rtc_gpio_init((gpio_num_t)SPI_DC);
    rtc_gpio_set_direction((gpio_num_t)SPI_DC, RTC_GPIO_MODE_OUTPUT_ONLY);
    rtc_gpio_set_level((gpio_num_t)SPI_DC, 0);
    rtc_gpio_hold_en((gpio_num_t)BL_DISPLAY);
    rtc_gpio_hold_en((gpio_num_t)SPI_RST);
    rtc_gpio_hold_en((gpio_num_t)CS_DISPLAY);
    rtc_gpio_hold_en((gpio_num_t)SPI_DC);
    gpio_deep_sleep_hold_en();
    esp_sleep_enable_ext0_wakeup((gpio_num_t)POWER_SENSE_PIN, 1);
    esp_deep_sleep_start();
  } else {
    bootinfo_tag_reboot("user-reboot");
    ESP.restart();
  }
}

// ----------------------------------------------------------------------------
// OTA updating screen
// ----------------------------------------------------------------------------
volatile int otaProgressFillW = 0;
volatile int otaProgressTarget = 0;

// Vertical layout of the updating frame. Every value here is a TEXT-TOP
// coordinate, not a baseline: loadVLWFont() selects the baseline_left datum and
// the drawing idiom in this file is setCursor(y - y1) with getTextBounds'
// y1 == -baseline, which lands the glyph box at y and puts the baseline below
// it. So "185" is where `DO NOT TURN OFF THE DEVICE` starts, and the line ends
// at 185 + the 16 px font's height - anything drawn at 198 is inside it. That
// is exactly how the accepted-bytes line ended up scribbled across the warning
// (and half erased by the band that was supposed to clear it), so the band is
// now placed from the measured bottom of the warning, not from a guess.
static const int OTA_TITLE_TOP = 120;  // 28 px "UPDATING..."
static const int OTA_BAR_TOP = 160;    // 8 px streaming bar (frame 2 px out)
static const int OTA_WARN_TOP = 185;   // 16 px "DO NOT TURN OFF THE DEVICE"
// Where the counters band may start. Written by showUpdatingScreen() from the
// measured line height of the warning; the initialiser is only a fallback for a
// counters call that somehow arrives before the frame was drawn.
static int otaCounterBandTop = OTA_WARN_TOP + 24;
// What the counters band currently says. The cache is file scope, not a static
// local of drawOTAProgressCounters(), so showUpdatingScreen() can drop it when
// it wipes the panel: a retry at the same 0 / N paints nothing otherwise.
static char otaCounterLastLine[48] = "";

void showUpdatingScreen() {
  // Start the bar empty, but keep any target already set by the OTA task
  // (the upload flow sets otaProgressTarget = 258 once the flash completes; the
  // animation in loop() uses it to fill the bar and trigger the reboot).
  otaProgressFillW = 0;

  int fadeTarget = currentBrightnessTarget;
  int fadeStepCount = (fadeTarget / 8) + 1;
  for (int level = fadeTarget; level >= 0; level -= 8) {
    ledcWrite(BL_DISPLAY, level);
    delay(FADE_DURATION_MS / fadeStepCount);
  }
  ledcWrite(BL_DISPLAY, 0);

  int16_t x1, y1;
  uint16_t w, h;

  display.startWrite();
  display.fillScreen(TFT_BLACK);
  // The counters band was wiped with the rest of the panel. Forget what it
  // said, or the next tick at an unchanged byte count returns early and leaves
  // the band blank until the transfer moves the number.
  otaCounterLastLine[0] = '\0';

  const char *title = "UPDATING...";
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  display.setTextColor(TFT_WHITE);
  display.getTextBounds(title, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, OTA_TITLE_TOP - y1);
  display.print(title);

  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  display.setTextColor(TFT_WHITE);
  const char *msg = "DO NOT TURN OFF THE DEVICE";
  display.getTextBounds(msg, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, OTA_WARN_TOP - y1);
  display.print(msg);
  // Hand the counters their floor: the line under this one starts below the
  // warning's measured box, whatever size the 16 px font turns out to be.
  otaCounterBandTop = OTA_WARN_TOP + (int)h + 8;
  int barX = DISPLAY_WIDTH / 2 - (260 / 2);
  drawAARoundRect(display, barX - 2, OTA_BAR_TOP - 2, 260 + 4, 8 + 4, 3,
                  TFT_CYAN);
  display.endWrite();

  fadeTarget = currentBrightnessTarget;
  fadeStepCount = (fadeTarget / 8) + 1;
  for (int level = 0; level <= fadeTarget; level += 8) {
    ledcWrite(BL_DISPLAY, level);
    delay(FADE_DURATION_MS / fadeStepCount);
  }
  ledcWrite(BL_DISPLAY, fadeTarget);
}

// The receiving frame's numbers line.
//
// A bar that creeps along tells the driver an install is happening; it does not
// tell them how far there is to go, and "is this thing stuck or is it just slow"
// is the question a person staring at a car dashboard actually asks. The counts
// come from bt_ota.cpp's counters (the bytes the unit itself accepted, which is
// also the resume token it will quote back if the link drops), and when nothing
// has arrived for a while the line says so - because at that moment the phone is
// the thing that has to do something, and the panel is the only screen in reach.
//
// Drawn by the display task from loop(), never by the BLE task; it repaints a
// fixed band under the bar and only when there is something new to say (a 64 KB
// milestone), so the flash write path is not interrupted by a text draw every
// frame. Built-in 5x7 glyphs on purpose: no VLW load, no font swap in the middle
// of a transfer, and a redraw this cheap can happen often without costing the
// link its throughput.
void drawOTAProgressCounters() {
  long done = 0, total = 0;
  otaInstallBytesSnapshot(&done, &total);
  if (total <= 0) return;  // no size declared: the bar is all there is

  char line[48];
  const unsigned long silentMs = otaQuietActive ? millis() - otaQuietLastByteMs : 0;
  if (silentMs > 8000) {
    // Silence, not slowness: a phone that walked away leaves the slot open for
    // the resume window, and the driver needs to know which of the two it is
    // looking at.
    snprintf(line, sizeof(line), "WAITING FOR PHONE %lus", (unsigned long)(silentMs / 1000UL));
  } else if (done >= total) {
    snprintf(line, sizeof(line), "%ld / %ld - CHECKING", done, total);
  } else {
    snprintf(line, sizeof(line), "%ld / %ld", done, total);
  }

  if (strcmp(otaCounterLastLine, line) == 0) return;
  snprintf(otaCounterLastLine, sizeof(otaCounterLastLine), "%s", line);

  // The band starts below the warning line (see OTA_WARN_TOP) and is cleared
  // and painted with the same metrics: measure with the built-in font selected,
  // so the erase rectangle covers exactly the glyphs being replaced.
  const int bandY = otaCounterBandTop;
  const int bandH = 13;
  display.startWrite();
  display.setTextFont(1);
  int16_t bx1, by1;
  uint16_t bw, bh;
  display.getTextBounds(line, 0, 0, &bx1, &by1, &bw, &bh);
  if ((int)bh > bandH) bh = bandH;  // never clear further down than measured
  display.fillRect(DISPLAY_WIDTH / 2 - 132, bandY, 264, bh, TFT_BLACK);
  display.setTextColor(otaQuietActive && silentMs > 8000 ? TFT_ORANGE : TFT_CYAN);
  display.setCursor(DISPLAY_WIDTH / 2 - (int)bw / 2 - bx1, bandY - by1);
  display.print(line);
  display.endWrite();
}

// Word-wrap a sentence into fixed line slots for the update screens. The VLW
// fonts are proportional, so the measurement has to be textWidth() and not a
// character count: 40 characters of this detail string spans 260 px or 400 px
// depending on the letters, and a 96-char sentence that overruns the panel is
// exactly how an error message stops being usable. Returns the number of lines
// filled; text that does not fit is cut with an ellipsis on the last one. The
// 47-character slot is what bounds the memory footprint (three lines, no heap):
// for a token made of nothing but wide glyphs a full slot can still end up wider
// than maxW and the panel clips it, so callers pass sentences, not raw tokens.
static int wrapOtaText(char lines[][48], int maxLines, int maxW, const char *src) {
  if (!src) src = "";
  const size_t total = strlen(src);
  size_t i = 0;
  int n = 0;
  while (i < total && n < maxLines) {
    while (src[i] == ' ' || src[i] == '\n')
      i++;  // a line never starts on a space or on a blank line
    char line[48];
    size_t len = 0, lastWord = 0, lineStart = i;
    while (i < total && src[i] != '\n') {
      if (len >= sizeof(line) - 1) break;  // slot full: hard break mid-word
      line[len] = src[i];
      line[len + 1] = '\0';
      if (src[i] == ' ') lastWord = len + 1;
      if ((int)display.textWidth(line) > maxW) {
        // This character does not fit. Cut at the last whole word when that
        // leaves something on the line, otherwise keep the characters we have -
        // a token longer than the panel still has to be shown somehow.
        if (lastWord >= 1 && lastWord < len) {
          i = lineStart + lastWord;
          len = lastWord;
        } else {
          i = lineStart + len;
        }
        break;
      }
      len++;
      i++;
    }
    while (len > 0 && line[len - 1] == ' ') len--;  // trim trailing space
    if (len == 0) break;                            // nothing consumed: stop
    line[len] = '\0';
    snprintf(lines[n], 48, "%s", line);
    n++;
    if (i < total && src[i] == '\n') i++;
  }
  if (i < total && n > 0 && n <= maxLines) {
    // Still text left over: spend the tail of the last line on an ellipsis so
    // the screen admits it is showing less than the log does.
    char *last = lines[n - 1];
    size_t l = strlen(last);
    if (l + 3 < 48) snprintf(last + l, 48 - l, "...");
    else if (l >= 3) snprintf(last + l - 3, 4, "...");
  }
  return n;
}

// Centre one line by baseline. getTextBounds() reports x1 == 0 by contract (see
// LGFX_ST7789_4::getTextBounds) and y1 == -baseline, so the pair of
// `- x1` / `- y1` terms is the documented idiom in this file, not a correction.
static void otaCenteredText(const char *s, int baselineY) {
  int16_t x1, y1;
  uint16_t w, h;
  display.getTextBounds(s, 0, 0, &x1, &y1, &w, &h);
  display.setCursor(DISPLAY_WIDTH / 2 - (w / 2) - x1, baselineY - y1);
  display.print(s);
}

// Same helper under a name the non-OTA panels can use.
static void panelCenteredText(const char *s, int baselineY) {
  otaCenteredText(s, baselineY);
}

// The two frames a firmware update ends on. Both are drawn with the compiled-in
// VLW arrays only - loadVLWFont() selects generated header data, it never opens
// a LittleFS file - and neither fades the backlight: a fade is two blocking
// delays and a second, and the panel is already lit and already showing the
// update screen, so the only thing to do is replace the picture.
void showOtaDoneScreen() {
  display.startWrite();
  display.fillScreen(TFT_BLACK);
  display.setTextColor(TFT_GREEN);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  otaCenteredText("UPDATE COMPLETE", 130);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  display.setTextColor(TFT_WHITE);
  otaCenteredText("REBOOTING", 185);
  display.endWrite();
}

// A failed install has to be readable from the driver's seat, not only in the
// phone's request log: "signature rejected" and "the Wi-Fi dropped at 92 %" need
// the same three seconds of attention from someone who may be standing next to a
// car. The reason sentence comes from the install handler (96 chars), the
// diagnostics are read live, and the last line is the only recovery instruction
// that works with no phone in range.
void showOtaErrorScreen(const char *reason, const char *detail, long bytesDone,
                        long bytesTotal) {
  char lines[3][48];
  char buf[96];

  display.startWrite();
  display.fillScreen(TFT_BLACK);

  // Pick the body font before wrapping, not after: wrapOtaText() measures with
  // textWidth(), and the font left loaded by whatever drew last is a different
  // size - measuring the 16 px sentence with the dashboard's 52 px speed font
  // would fit two words per line and wrap a one-line reason into three.
  display.setTextColor(TFT_WHITE);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  int nLines = wrapOtaText(lines, 3, DISPLAY_WIDTH - 60,
                           (detail && detail[0]) ? detail : "update failed");
  if (nLines == 0) {
    // A detail string that wraps to nothing (spaces and newlines only) must not
    // leave the screen without its one useful line.
    snprintf(lines[0], 48, "update failed");
    nLines = 1;
  }

  display.setTextColor(TFT_RED);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  otaCenteredText("UPDATE FAILED", 92);

  display.setTextColor(TFT_WHITE);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  int y = 152;
  for (int i = 0; i < nLines; i++) {
    otaCenteredText(lines[i], y);
    y += 26;
  }

  display.setTextColor(TFT_GREEN);
  // The smallest text on this screen. loadVLWFont() maps only the 16px/28px/
  // DS_DIGIT paths to VLW arrays and resolves anything else - this one included -
  // to the compiled-in Conthrax_SemiBold4pt7b bitmap, so the diagnostics cost no
  // flash read and no LittleFS mount. Same path src/ui.cpp uses for small text.
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
  if (bytesTotal > 0)
    snprintf(buf, sizeof(buf), "bytes %ld/%ld  heap %lu/%lu",
             bytesDone, bytesTotal, (unsigned long)ESP.getFreeHeap(),
             (unsigned long)ESP.getMaxAllocHeap());
  else
    snprintf(buf, sizeof(buf), "bytes %ld  heap %lu/%lu", bytesDone,
             (unsigned long)ESP.getFreeHeap(), (unsigned long)ESP.getMaxAllocHeap());
  otaCenteredText(buf, 246);
  snprintf(buf, sizeof(buf), "ble %s  reason %s",
           btLinkState() == 2 ? "linked" : "idle",
           (reason && reason[0]) ? reason : "failed");
  otaCenteredText(buf, 264);

  display.setTextColor(TFT_CYAN);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  otaCenteredText("HOLD TRIP BUTTON 3s TO RESTART", 300);
  display.endWrite();
}

void updateOTAProgress(int progress, int total) {
  // An install with an undeclared size still reaches this callback with whatever
  // Update reports: a total of 0 made this an integer divide-by-zero, which is a hardware exception on the
  // ESP32 - the board reset in the middle of an update instead of showing a
  // progress bar (issue #38). Unknown size: leave the bar where it is.
  if (total <= 0) return;
  if (progress < 0) progress = 0;
  int targetW = (260L * progress) / total;
  // Cap the streaming bar just below full so the display can never restart
  // the board on its own: fillW >= 258 (the reboot point in loop()) is only
  // reachable via otaProgressTarget = 258, which the OTA task sets AFTER
  // Update.end(true) succeeds. A reboot during the last 0.8% used to flash
  // a truncated image and roll back on the next boot.
  if (targetW > 254) targetW = 254;
  if (targetW > otaProgressTarget)
    otaProgressTarget = targetW;
}

// ----------------------------------------------------------------------------
// Pairing panel (BLE Secure Connections passkey)
// ----------------------------------------------------------------------------
// The unit is the display side of the pairing (ESP_IO_CAP_OUT in src/bt.cpp: it
// shows the code, the phone types it), so the six-digit number that the whole
// encrypted link rests on has to be readable from where a person actually is.
// Before this panel it existed only in the serial log, which made pairing a
// dashboard that is already wired into a car need a USB cable - a bench-only
// feature dressed up as an in-car one.
//
// Like the update screens, this is drawn by the task that owns the panel: the
// loop reads btPairingActive()/btPairingPasskey() and calls here, never the BLE
// security callback (the panel is not writable from that task). It stays up until
// the pairing lands or the stack's own window closes (60 s, see the telemetry
// pump in src/bt.cpp), and the dashboard returns with forceFullRedraw.
void showPairingScreen(uint32_t passkey) {
  char code[8];
  char name[20];
  char buf[56];
  int16_t x1, y1;
  uint16_t w, h;

  snprintf(code, sizeof(code), "%06lu", (unsigned long)passkey);
  btAdvertisedName(name, sizeof(name));

  display.startWrite();
  display.fillScreen(TFT_BLACK);

  display.setTextColor(TFT_CYAN);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_28px.vlw");
  panelCenteredText("PAIRING", 46);

  // Six digits at the size the speed number uses. Which size that turns out to
  // be is measured, not assumed: the fonts are proportional-ish per glyph and a
  // code that runs off the glass is worse than a code that is merely small, so
  // the 28 px 7-segment font takes over when 120 px does not fit.
  display.setTextColor(TFT_WHITE);
  display.loadVLWFont("/Fonts/DS-DIGIT_120px.vlw");
  int codeBaseline = 196;
  if ((int)display.textWidth(code) > DISPLAY_WIDTH - 48) {
    display.loadVLWFont("/Fonts/DS-DIGIT_28px.vlw");
    codeBaseline = 150;
  }
  int codeW = (int)display.textWidth(code);
  int codeH = display.fontHeight();
  // The frame is drawn before the digits so the anti-aliased corners cannot
  // overwrite their own number.
  drawAARoundRect(display, DISPLAY_WIDTH / 2 - codeW / 2 - 10,
                  codeBaseline - codeH + 8, codeW + 20, codeH - 8, 5,
                  TFT_CYAN);
  display.setCursor(DISPLAY_WIDTH / 2 - codeW / 2, codeBaseline);
  display.print(code);

  int yNote = 226, yHowto = 248, yName = 270;
  if (codeBaseline < 180) {
    yNote = 196;
    yHowto = 218;
    yName = 240;
  }
  display.setTextColor(TFT_WHITE);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_16px.vlw");
  panelCenteredText("TYPE THIS CODE ON YOUR PHONE", yNote);
  panelCenteredText("IN THE APP: VEHICLES - ADD VEHICLE", yHowto);
  // The name, so the number on the glass and the name in the phone's scan list
  // can be matched by eye (two units in range is the common case).
  display.setTextColor(TFT_GREEN);
  snprintf(buf, sizeof(buf), "THIS DASHBOARD: %s", name);
  panelCenteredText(buf, yName);
  display.endWrite();

  logPrintf("Pairing panel: code on the display (%d px digits, %s)\n", codeH,
            name);
}

// ----------------------------------------------------------------------------
// Filesystem (SPIFFS) initialization
// ----------------------------------------------------------------------------
void initFilesystem() {
  if (!LittleFS.begin(false)) {
    logPrintf("LittleFS mount failed, formatting...\n");
    if (!LittleFS.begin(true)) {
      logPrintf("LittleFS format+re-mount failed!\n");
      return;
    }
  }
  logPrintf("LittleFS mounted OK\n");
}

// ----------------------------------------------------------------------------
// FPS overlay
// ----------------------------------------------------------------------------
void drawFpsOverlay() {
  static char lastFpsStr[48] = "";
  static bool lastStateBig = false;
  static int lastAnchorX = -1, lastAnchorY = -1;
  static int lastBoxW = 0, lastBoxH = 0;
  static unsigned long lastFpsDrawTime = 0;
  int anchorX = BIG_CENTER_X + OFFSET_BIG_FPS_X;
  int anchorY = BIG_CENTER_Y + OFFSET_BIG_FPS_Y;
  unsigned long now = millis();
  if (now - lastFpsDrawTime < 250 && lastStateBig)
    return;
  lastFpsDrawTime = now;
  if (!showFpsCounter || lastAnchorX != anchorX || lastAnchorY != anchorY) {
    if (lastStateBig && lastAnchorX >= 0) {
      display.startWrite();
      display.fillRect(lastAnchorX - (lastBoxW / 2), lastAnchorY - (lastBoxH / 2),
                       lastBoxW, lastBoxH, TFT_BLACK);
      display.endWrite();
      lastStateBig = false;
      lastFpsStr[0] = '\0';
    }
    lastAnchorX = anchorX;
    lastAnchorY = anchorY;
    lastBoxW = 0;
  }

  if (!showFpsCounter)
    return;
  char fpsBuf[48];
  snprintf(fpsBuf, sizeof(fpsBuf), "%.1f | AVG %.1f | %.1f", currentMeasuredFps,
           currentAverageFps, temperatureRead());
  if (strcmp(fpsBuf, lastFpsStr) == 0 && lastStateBig)
    return;

  display.startWrite();
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
  display.setTextColor(TFT_GREEN);
  int16_t tx1, ty1;
  uint16_t tw, th;
  display.getTextBounds(fpsBuf, 0, 0, &tx1, &ty1, &tw, &th);
  int16_t ccx, ccy;
  uint16_t cw;
  display.getTextBounds("c", 0, 0, &ccx, &ccy, &cw, &th);
  int boxW = 2 + tw + 3 + 1 + cw + 2;
  int boxH = th + 6;
  if (lastBoxW > 0)
    display.fillRect(lastAnchorX - (lastBoxW / 2), lastAnchorY - (lastBoxH / 2),
                     lastBoxW, lastBoxH, TFT_BLACK);
  int boxLeft = anchorX - (boxW / 2);
  int boxTop = anchorY - (boxH / 2);
  display.fillRect(boxLeft, boxTop, boxW, boxH, TFT_BLACK);
  int textBaseline = boxTop + 3 - ty1;
  display.setCursor(boxLeft + 2, textBaseline);
  display.print(fpsBuf);
  int cx = display.getCursorX();
  int cy = boxTop + (boxH / 2) - 1;
  drawAACircle(display, cx + 1, cy, 1, TFT_GREEN);
  display.setCursor(cx + 4, textBaseline);
  display.print("c");
  drawDebugBox(display, boxLeft, boxTop, boxW, boxH);
  strcpy(lastFpsStr, fpsBuf);
  lastStateBig = true;
  lastBoxW = boxW;
  lastBoxH = boxH;
  display.endWrite();
}

// ----------------------------------------------------------------------------
// GPS debug overlay (RX bytes / NAV-PVT frames / last fix info)
// Drawn as a solid full-width strip at the top so nothing shows underneath.
// ----------------------------------------------------------------------------
void drawGpsDebugOverlay() {
  if (!showGpsDebug)
    return;
  static unsigned long lastGpsDrawTime = 0;
  static char lastGpsStr[128] = "";
  static unsigned long lastGpsBytes = 0;
  unsigned long now = millis();
  if (now - lastGpsDrawTime < 500)
    return;
  unsigned long rate = 0;
  if (lastGpsDrawTime > 0)
    rate = (gpsRxBytes - lastGpsBytes) * 1000 / (now - lastGpsDrawTime);
  lastGpsDrawTime = now;
  lastGpsBytes = gpsRxBytes;

  char gpsBuf[128];
  snprintf(gpsBuf, sizeof(gpsBuf),
           "RX %lu @%luB/s | SYNC %lu | CKFAIL %lu | %dbaud\n"
           "PVT %lu | OVR %lu | fix %d | SV %d | %.5f %.5f",
           (unsigned long)gpsRxBytes, (unsigned long)rate,
           (unsigned long)ubxSyncSeen, (unsigned long)ubxCkFail, GPS_BAUD,
           (unsigned long)ubxFramesParsed, (unsigned long)ubxOversize,
           (int)ubxLastFixType, (int)ubxLastNumSv, ubxLastLat, ubxLastLon);
  if (strcmp(gpsBuf, lastGpsStr) == 0)
    return;
  // Cache the complete two-line string BEFORE it is split for drawing. The
  // strcpy used to sit at the bottom of this function, after the '\n' had been
  // replaced with a terminator, so the cache only ever held the first line and
  // the strcmp guard above could never match - the strip repainted on every
  // 500 ms sample even when every value was static (issue #15).
  snprintf(lastGpsStr, sizeof(lastGpsStr), "%s", gpsBuf);

  int w = display.width();
  int lineH = 14;
  int stripH = lineH * 2 + 8;
  display.startWrite();
  display.fillRect(0, 0, w, stripH, TFT_BLACK);
  display.loadVLWFont("/Fonts/Conthrax_SemiBold_10px.vlw");
  display.setTextColor(TFT_CYAN);
  char *nl = strchr(gpsBuf, '\n');
  if (nl) {
    *nl = '\0';
    display.setCursor(4, 6);
    display.print(gpsBuf);
    display.setCursor(4, 6 + lineH);
    display.print(nl + 1);
  } else {
    display.setCursor(4, 6);
    display.print(gpsBuf);
  }
  drawDebugBox(display, 0, 0, w, stripH);
  display.endWrite();
}
