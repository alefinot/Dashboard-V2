// Widget-mode layout: the model, the sanitizer, the wire format and storage.
//
// With ENABLE_WIDGET_MODE on, the classic dashboard is replaced by the widgets
// described by one versioned JSON document - the phone edits it, the unit owns
// what a valid one is. The document lives in the `cfg` NVS namespace under the
// single key "WLAY" (structured, validated data, not a scalar setting, so it
// deliberately bypasses CFG_TABLE), and it travels whole over `layout.get` /
// `layout.set` / `layout.reset` (AGENTS.md rule 17: these names, the JSON shape
// below and the app's LayoutJson.kt are one contract, changed together).
//
// Everything that enters through layoutApplyJson() is sanitized before it can
// reach RAM or flash: coordinates are snapped to the 4 px grid and clamped
// inside the panel, overlapping widgets are dropped, unknown or duplicated
// element ids are dropped, a second weather widget is dropped, and bands
// (spans, grid, radius, title length) are clamped. A corrupt blob at boot is
// the same as no blob - the renderer then keeps drawing classic or derives a
// layout from it - because a broken screen the owner can only recover by
// reflashing is the failure mode this file exists to prevent.
//
// The layout is small by construction (8 widgets, 18 placeable elements, each
// at most once), so one static serialization buffer under WIDGET_BLOB_CAP holds
// any accepted document, plus its natural sizes, inside one RPC reply. No heap,
// per frame or otherwise (rule 14).

#include "dashboard.h"

#include <stdarg.h>
#include <string.h>
#include <stdio.h>
#include <ctype.h>

// The document schema this firmware speaks. `layout.set` refuses anything else
// outright rather than guessing at a future shape; a boot load of a future
// version degrades to "nothing stored", which is the safe state.
#define LAYOUT_DOC_VERSION 1
#define LAYOUT_NVS_KEY "WLAY"

static const char *const kElemNames[WELEM_COUNT] = {
  "speed", "speedUnit", "speedSource", "clock", "date", "odo", "sat", "tmr",
  "bat", "avgSpeed", "maxSpeed", "avgKml", "instKml", "fuelLtrs", "signature",
  "ble", "barLeft", "barRight",
};

const char *widgetElemName(WidgetElem e) {
  return e < WELEM_COUNT ? kElemNames[e] : "";
}

bool widgetElemByName(const char *name, WidgetElem *out) {
  if (!name || !*name) return false;
  for (uint8_t i = 0; i < WELEM_COUNT; i++) {
    if (!strcmp(name, kElemNames[i])) {
      *out = (WidgetElem)i;
      return true;
    }
  }
  return false;
}

// ---------------------------------------------------------------------------
// RAM state
// ---------------------------------------------------------------------------

static WidgetDef s_widgets[WIDGET_MAX];
static uint8_t s_count;          // accepted widgets, 0..WIDGET_MAX
static bool s_stored;            // NVS holds a document (it may be empty: user choice)
static uint32_t s_generation;    // bumped on every change; the renderer watches it

// Last rendered natural size per element (0 = never measured since boot). The
// draw pass records them (phase 3); layout.get reports them so the app can warn
// about cells smaller than their content. They are a live report, not stored.
static uint16_t s_natW[WELEM_COUNT], s_natH[WELEM_COUNT];

// One serialization/persistence buffer. The staging array keeps layout.set
// transactional: sanitize into staging, serialize (which also proves the blob
// fits the reply budget), persist, and only then make the document live. A
// rejected save cannot leave a half-applied screen behind.
static char s_buf[WIDGET_BLOB_CAP + 1];
static WidgetDef s_staged[WIDGET_MAX];

void layoutNoteNatural(WidgetElem e, uint16_t w, uint16_t h) {
  if (e >= WELEM_COUNT) return;
  s_natW[e] = w;
  s_natH[e] = h;
}

bool layoutNatural(WidgetElem e, uint16_t *w, uint16_t *h) {
  if (e >= WELEM_COUNT || !s_natW[e]) return false;
  if (w) *w = s_natW[e];
  if (h) *h = s_natH[e];
  return true;
}

bool layoutStored() { return s_stored; }
uint32_t layoutGeneration() { return s_generation; }
int layoutWidgetCount() { return s_count; }

const WidgetDef *layoutWidgetAt(int i) {
  if (i < 0 || i >= s_count) return nullptr;
  return &s_widgets[i];
}

// ---------------------------------------------------------------------------
// Small fixed-buffer helpers (rule 14: no heap on this path)
// ---------------------------------------------------------------------------

// Append printf into a capped buffer, advancing *used. Returns false the first
// time the text would not fit; every caller threads that flag, so a truncated
// serialization becomes one honest "doesn't fit" answer instead of half JSON.
static bool cat(char *buf, size_t cap, size_t *used, const char *fmt, ...) {
  if (*used >= cap) return false;
  va_list ap;
  va_start(ap, fmt);
  const int n = vsnprintf(buf + *used, cap - *used, fmt, ap);
  va_end(ap);
  if (n < 0 || (size_t)n >= cap - *used) return false;
  *used += (size_t)n;
  return true;
}

static int clampi(int v, int lo, int hi) {
  if (v < lo) return lo;
  if (v > hi) return hi;
  return v;
}

// Floor to the 4 px grid everything aligns to.
static int snap4(int v) { return (v / WIDGET_SNAP) * WIDGET_SNAP; }

// "#rrggbb" (or the short "#rgb") read as leniently as the app's own color
// field; anything else - including a non-string - keeps the caller's default.
// Lower-case out, exactly the form CFG_TABLE colors use.
static void sanitizeColor(JsonVariantConst v, const char *dflt, char *out) {
  snprintf(out, 8, "%s", dflt);
  const char *s = v.as<const char *>();
  if (!s) return;
  if (*s == '#') s++;
  const size_t n = strlen(s);
  char tmp[7];
  if (n == 3) {  // "#f80" -> "ff8800"
    tmp[0] = s[0]; tmp[1] = s[0];
    tmp[2] = s[1]; tmp[3] = s[1];
    tmp[4] = s[2]; tmp[5] = s[2];
  } else if (n == 6) {
    memcpy(tmp, s, 6);
  } else {
    return;
  }
  tmp[6] = 0;
  for (int i = 0; i < 6; i++)
    if (!isxdigit((unsigned char)tmp[i])) return;
  out[0] = '#';
  for (int i = 0; i < 6; i++) out[1 + i] = (char)tolower((unsigned char)tmp[i]);
  out[7] = 0;
}

// Titles go into the layout JSON unescaped later, so anything that would need
// escaping is dropped here rather than inventing an escape pass in three
// places. Printable ASCII without the quotes and backslash, 16 chars.
static void sanitizeTitle(const char *s, char *out) {
  int o = 0;
  for (; s && *s && o < WIDGET_TITLE_LEN - 1; s++) {
    const unsigned char c = (unsigned char)*s;
    if (c >= ' ' && c <= '~' && c != '"' && c != '\\') out[o++] = (char)c;
  }
  out[o] = 0;
}

// ---------------------------------------------------------------------------
// The sanitizer
// ---------------------------------------------------------------------------

static void widgetDefaults(WidgetDef *d) {
  // The weather card's own look is the baseline every new widget starts from.
  snprintf(d->bg, sizeof(d->bg), "#0f0f0f");
  snprintf(d->border, sizeof(d->border), "#454545");
  snprintf(d->titleColor, sizeof(d->titleColor), "#ffffff");
  d->title[0] = 0;
  d->radius = 4;
  d->rows = 2;
  d->cols = 2;
  d->gap = 4;
  d->pad = 8;
}

static bool overlapsAny(const WidgetDef *ws, int n, int x, int y, int w, int h) {
  for (int i = 0; i < n; i++) {
    const WidgetDef &o = ws[i];
    if (x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h) return true;
  }
  return false;
}

// Sanitize `in` into `out` (which must hold WIDGET_MAX widgets) and return how
// many were accepted. Rejects are silent and per-widget/item by design: the
// caller echoes the accepted document back, so what the phone shows afterwards
// is the ground truth, not what it tried to send.
static int sanitizeWidgets(JsonVariantConst in, WidgetDef *out) {
  const int scrW = DISPLAY_WIDTH;
  const int scrH = DISPLAY_HEIGHT;
  uint32_t usedElems = 0;   // one bit per element: each appears at most once on screen
  bool weatherTaken = false;
  int n = 0;

  for (JsonVariantConst w : in["widgets"].as<JsonArrayConst>()) {
    if (n >= WIDGET_MAX) break;
    if (!w.is<JsonObjectConst>()) continue;

    WidgetDef &d = out[n];
    widgetDefaults(&d);
    d.itemCount = 0;

    const char *kind = w["kind"] | "panel";
    if (!strcmp(kind, "weather")) d.kind = WK_WEATHER;
    else if (!strcmp(kind, "panel")) d.kind = WK_PANEL;
    else continue;  // A kind this firmware has no renderer for: drop the widget.
    if (d.kind == WK_WEATHER) {
      if (weatherTaken) continue;  // One weather widget per screen.
      weatherTaken = true;
    }

    int x = clampi(snap4(w["x"] | 0), 0, scrW - 16);
    int y = clampi(snap4(w["y"] | 0), 0, scrH - 16);
    int wi = max(16, snap4(w["w"] | 40));
    int hi = max(16, snap4(w["h"] | 40));
    if (x + wi > scrW) wi = snap4(scrW - x);
    if (y + hi > scrH) hi = snap4(scrH - y);
    if (wi < 16 || hi < 16) continue;  // No room left on the panel at that corner.
    if (overlapsAny(out, n, x, y, wi, hi)) continue;  // No stacking widgets.
    d.x = (int16_t)x;
    d.y = (int16_t)y;
    d.w = (int16_t)wi;
    d.h = (int16_t)hi;

    sanitizeColor(w["bg"], "#0f0f0f", d.bg);
    sanitizeColor(w["border"], "#454545", d.border);
    sanitizeColor(w["titleColor"], "#ffffff", d.titleColor);
    d.radius = (uint8_t)clampi(w["radius"] | 4, 0, 8);
    sanitizeTitle(w["title"] | "", d.title);

    if (d.kind == WK_PANEL) {
      d.rows = (uint8_t)clampi(w["rows"] | 2, 1, 6);
      d.cols = (uint8_t)clampi(w["cols"] | 2, 1, 6);
      d.gap = (uint8_t)clampi(w["gap"] | 4, 0, 32);
      d.pad = (uint8_t)clampi(w["pad"] | 8, 0, 32);
      for (JsonVariantConst it : w["items"].as<JsonArrayConst>()) {
        if (d.itemCount >= WIDGET_MAX_ITEMS) break;
        if (!it.is<JsonObjectConst>()) continue;
        WidgetElem e;
        if (!widgetElemByName(it["id"] | "", &e)) continue;  // Unknown id.
        const uint32_t bit = 1u << (uint8_t)e;
        if (usedElems & bit) continue;  // Placed once, and this is the second time.
        usedElems |= bit;
        WidgetItem *ci = &d.items[d.itemCount++];
        ci->elem = (uint8_t)e;
        // Spans fit the widget's own grid: 1..3 and never past cols/rows.
        ci->colSpan = (uint8_t)clampi(it["colSpan"] | 1, 1, d.cols < 3 ? d.cols : 3);
        ci->rowSpan = (uint8_t)clampi(it["rowSpan"] | 1, 1, d.rows < 3 ? d.rows : 3);
      }
    } else {
      // The weather widget owns its card whole; no grid, no children.
      d.rows = 1;
      d.cols = 1;
      d.gap = 0;
      d.pad = 0;
    }

    n++;
  }
  return n;
}

// ---------------------------------------------------------------------------
// Serialization (the canonical form - this is also what gets stored)
// ---------------------------------------------------------------------------

static int serializeWidgets(const WidgetDef *ws, int count, char *out, size_t cap,
                            bool withNatural) {
  size_t u = 0;
  bool ok = cat(out, cap, &u, "{\"v\":%d,\"widgets\":[", LAYOUT_DOC_VERSION);
  for (int i = 0; i < count && ok; i++) {
    const WidgetDef &d = ws[i];
    ok = cat(out, cap, &u, "%s{\"id\":%d,\"kind\":\"%s\",\"x\":%d,\"y\":%d,\"w\":%d,\"h\":%d",
             i ? "," : "", i + 1, d.kind == WK_WEATHER ? "weather" : "panel",
             d.x, d.y, d.w, d.h);
    if (ok && d.title[0]) ok = cat(out, cap, &u, ",\"title\":\"%s\"", d.title);
    if (ok) ok = cat(out, cap, &u, ",\"bg\":\"%s\",\"border\":\"%s\",\"radius\":%u",
                     d.bg, d.border, (unsigned)d.radius);
    if (ok && d.title[0]) ok = cat(out, cap, &u, ",\"titleColor\":\"%s\"", d.titleColor);
    if (ok && d.kind == WK_PANEL) {
      ok = cat(out, cap, &u, ",\"rows\":%u,\"cols\":%u,\"gap\":%u,\"pad\":%u,\"items\":[",
               (unsigned)d.rows, (unsigned)d.cols, (unsigned)d.gap, (unsigned)d.pad);
      for (int j = 0; j < d.itemCount && ok; j++) {
        const WidgetItem &it = d.items[j];
        ok = cat(out, cap, &u, "%s{\"id\":\"%s\",\"colSpan\":%u,\"rowSpan\":%u}",
                 j ? "," : "", widgetElemName((WidgetElem)it.elem),
                 (unsigned)it.colSpan, (unsigned)it.rowSpan);
      }
      ok = cat(out, cap, &u, "]") && ok;
    }
    ok = cat(out, cap, &u, "}") && ok;
  }
  ok = cat(out, cap, &u, "]") && ok;

  if (withNatural && ok) {
    // Only elements measured since boot. An absent id tells the app "no
    // opinion yet", which is honest - inventing a size would fake a warning
    // (or fake its absence).
    ok = cat(out, cap, &u, ",\"natural\":[");
    bool firstNat = true;
    for (uint8_t e = 0; e < WELEM_COUNT && ok; e++) {
      if (!s_natW[e]) continue;
      ok = cat(out, cap, &u, "%s{\"id\":\"%s\",\"w\":%u,\"h\":%u}",
               firstNat ? "" : ",", kElemNames[e], (unsigned)s_natW[e], (unsigned)s_natH[e]);
      firstNat = false;
    }
    ok = cat(out, cap, &u, "]") && ok;
  }
  ok = cat(out, cap, &u, "}") && ok;
  if (!ok) return 0;
  return (int)u;
}

int layoutSerialize(char *out, size_t cap, bool withNatural) {
  return serializeWidgets(s_widgets, s_count, out, cap, withNatural);
}

// ---------------------------------------------------------------------------
// Apply / persist / erase
// ---------------------------------------------------------------------------

int layoutApplyJson(JsonVariantConst doc, const char **why) {
  if (!doc.is<JsonObjectConst>()) {
    *why = "bad_param";
    return -1;
  }
  if (doc["v"].as<int>() != LAYOUT_DOC_VERSION) {
    *why = "bad_version";
    return -1;
  }

  const int n = sanitizeWidgets(doc, s_staged);

  // Serialize the accepted document FIRST: this proves the canonical form fits
  // both the storage blob and one future layout.get reply before anything
  // about the screen changes.
  const int len = serializeWidgets(s_staged, n, s_buf, sizeof(s_buf), false);
  if (len <= 0) {
    *why = "too_large";  // Should be unreachable given the caps; refuse, don't truncate.
    return -1;
  }

  NvsSession session("cfg", false);
  if (session.opened() && !session.nvs.putString(LAYOUT_NVS_KEY, s_buf))
    logPrintf("Layout: NVS write failed - the new layout lives until the next reboot\n");

  memcpy(s_widgets, s_staged, sizeof(WidgetDef) * (size_t)n);
  s_count = (uint8_t)n;
  s_stored = true;
  s_generation++;
  logPrintf("Layout: accepted %d widget(s), %d B\n", n, len);
  return n;
}

void layoutErase() {
  NvsSession session("cfg", false);
  if (session.opened() && session.nvs.remove(LAYOUT_NVS_KEY) != ESP_OK)
    logPrintf("Layout: NVS key '%s' was not there to remove\n", LAYOUT_NVS_KEY);
  s_count = 0;
  s_stored = false;
  s_generation++;
  logPrintf("Layout: cleared - widget mode will re-derive from the classic layout\n");
}

int layoutStoreWidgets(const WidgetDef *defs, int count) {
  if (count < 0) count = 0;
  if (count > WIDGET_MAX) count = WIDGET_MAX;

  // The trusted-input rules are the sanitizer's, applied to RAM: snap and
  // clamp the bounds, no overlaps, each element once, one weather widget.
  WidgetDef tmp[WIDGET_MAX];
  int n = 0;
  uint32_t usedElems = 0;
  bool weatherTaken = false;
  for (int i = 0; i < count; i++) {
    WidgetDef d = defs[i];
    int x = clampi(snap4(d.x), 0, DISPLAY_WIDTH - 16);
    int y = clampi(snap4(d.y), 0, DISPLAY_HEIGHT - 16);
    int w = max(16, snap4(d.w));
    int h = max(16, snap4(d.h));
    if (x + w > DISPLAY_WIDTH) w = snap4(DISPLAY_WIDTH - x);
    if (y + h > DISPLAY_HEIGHT) h = snap4(DISPLAY_HEIGHT - y);
    if (w < 16 || h < 16) continue;
    if (overlapsAny(tmp, n, x, y, w, h)) continue;
    if (d.kind == WK_WEATHER) {
      if (weatherTaken) continue;
      weatherTaken = true;
    }
    d.x = (int16_t)x;
    d.y = (int16_t)y;
    d.w = (int16_t)w;
    d.h = (int16_t)h;
    int keep = 0;
    for (int j = 0; j < d.itemCount && keep < WIDGET_MAX_ITEMS; j++) {
      const uint32_t bit = 1u << d.items[j].elem;
      if (usedElems & bit) continue;
      usedElems |= bit;
      d.items[j].colSpan = (uint8_t)clampi(d.items[j].colSpan, 1, d.cols < 3 ? d.cols : 3);
      d.items[j].rowSpan = (uint8_t)clampi(d.items[j].rowSpan, 1, d.rows < 3 ? d.rows : 3);
      d.items[keep++] = d.items[j];  // compact in place: keep <= j always
    }
    d.itemCount = (uint8_t)keep;
    tmp[n++] = d;
  }

  // Serialize first, exactly like layoutApplyJson: nothing about the screen
  // changes unless the canonical form fits the blob and one future reply.
  const int len = serializeWidgets(tmp, n, s_buf, sizeof(s_buf), false);
  if (len <= 0) {
    logPrintf("Layout: derived document does not serialize - kept as-is\n");
    return -1;
  }

  NvsSession session("cfg", false);
  if (session.opened() && !session.nvs.putString(LAYOUT_NVS_KEY, s_buf))
    logPrintf("Layout: NVS write failed - the new layout lives until the next reboot\n");

  memcpy(s_widgets, tmp, sizeof(WidgetDef) * (size_t)n);
  s_count = (uint8_t)n;
  s_stored = true;
  s_generation++;
  logPrintf("Layout: stored %d widget(s), %d B (derived)\n", n, len);
  return n;
}

// ---------------------------------------------------------------------------
// Boot load
// ---------------------------------------------------------------------------

void layoutInit() {
  NvsSession session("cfg", true);
  if (!session.opened()) return;
  const size_t len = session.nvs.getString(LAYOUT_NVS_KEY, s_buf, sizeof(s_buf));
  if (len == 0) return;  // Nothing stored: classic (or derive, once the mode is on).
  if (len >= sizeof(s_buf)) {  // Truncated read: the blob outran the cap. Untrusted.
    logPrintf("Layout: stored blob exceeds %d B - ignored\n", WIDGET_BLOB_CAP);
    return;
  }
  JsonDocument doc;
  if (deserializeJson(doc, s_buf, len)) {
    logPrintf("Layout: stored blob is not JSON - ignored, deriving from classic when needed\n");
    return;
  }
  if (doc["v"].as<int>() != LAYOUT_DOC_VERSION) {
    logPrintf("Layout: stored version %d unsupported - ignored\n", doc["v"].as<int>());
    return;
  }
  // Same sanitizer as a live set: what reached flash through an older build is
  // re-checked against today's bounds, and anything invalid degrades per item.
  s_count = (uint8_t)sanitizeWidgets(doc.as<JsonVariantConst>(), s_widgets);
  s_stored = true;
  logPrintf("Layout: loaded %d widget(s) from NVS\n", s_count);
}
