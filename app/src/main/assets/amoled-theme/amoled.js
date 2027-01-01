(() => {
  "use strict";

  let active = false;
  let observer = null;
  let rafId = 0;
  const pending = new Set();
  const SKIP_TAGS = new Set([
    "IMG", "VIDEO", "PICTURE", "SOURCE", "CANVAS", "SVG", "PATH", "G", "CIRCLE",
    "RECT", "POLYGON", "LINE", "IFRAME", "EMBED", "OBJECT", "AUDIO", "SCRIPT",
    "STYLE", "LINK", "META", "NOSCRIPT", "OPTION", "OPTGROUP"
  ]);
  const INTERACTIVE_TAGS = new Set(["BUTTON", "A"]);

  function parseRgba(str) {
    if (!str || str === "transparent") return null;
    const m = str.match(/rgba?\(\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)(?:[,\s/]+([\d.]+))?\s*\)/i);
    if (!m) return null;
    const a = m[4] === undefined ? 1 : parseFloat(m[4]);
    if (a < 0.25) return null;
    return [parseFloat(m[1]), parseFloat(m[2]), parseFloat(m[3]), a];
  }

  function luminance(r, g, b) {
    const ch = (v) => {
      const s = v / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    };
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b);
  }

  function saturation(r, g, b) {
    const max = Math.max(r, g, b);
    const min = Math.min(r, g, b);
    return max === 0 ? 0 : (max - min) / max;
  }

  function processElement(el) {
    if (!active || !el || el.nodeType !== 1) return;
    const tag = el.tagName;
    if (SKIP_TAGS.has(tag)) return;
    if (tag === "HTML" || tag === "BODY") {
      if (el.getAttribute("data-rav-amoled-bg") !== "1") {
        el.setAttribute("data-rav-amoled-bg", "1");
      }
      return;
    }

    let cs;
    try {
      cs = window.getComputedStyle(el);
    } catch (_) {
      return;
    }

    // Never override elements displaying photos/hero banners via background-image url(...)
    const bgImg = cs.backgroundImage;
    const hasPhotoBg = bgImg && bgImg.includes("url(");

    const bg = parseRgba(cs.backgroundColor);
    if (bg && !hasPhotoBg) {
      const lum = luminance(bg[0], bg[1], bg[2]);
      const sat = saturation(bg[0], bg[1], bg[2]);
      const isInteractive = INTERACTIVE_TAGS.has(tag) || el.getAttribute("role") === "button";

      // Promote dark gray surfaces (YouTube/Reddit/GitHub/X dark) OR neutral light surfaces (#fff/#f5f5f5)
      // while preserving colorful brand buttons, chips, and badges.
      if (lum <= 0.14 && sat < 0.35) {
        el.setAttribute("data-rav-amoled-bg", "1");
      } else if (lum >= 0.72 && sat < 0.20 && !(isInteractive && sat > 0.12)) {
        el.setAttribute("data-rav-amoled-bg", "1");
      } else if (el.getAttribute("data-rav-amoled-bg") === "1") {
        el.removeAttribute("data-rav-amoled-bg");
      }
    }

    // Adjust dark unreadable text on pages turned AMOLED black
    const fg = parseRgba(cs.color);
    if (fg) {
      const fgLum = luminance(fg[0], fg[1], fg[2]);
      const fgSat = saturation(fg[0], fg[1], fg[2]);
      if (fgLum < 0.22 && fgSat < 0.35) {
        el.setAttribute("data-rav-amoled-fg", "1");
      } else if (fgLum < 0.36 && fgSat < 0.28 && tag !== "A") {
        el.setAttribute("data-rav-amoled-muted", "1");
      }
    }

    // Soften harsh light borders
    const bd = parseRgba(cs.borderTopColor);
    if (bd && parseFloat(cs.borderTopWidth) > 0) {
      const bdLum = luminance(bd[0], bd[1], bd[2]);
      if (bdLum >= 0.65 && saturation(bd[0], bd[1], bd[2]) < 0.25) {
        el.setAttribute("data-rav-amoled-bd", "1");
      }
    }
  }

  function flushPending() {
    rafId = 0;
    if (!active) {
      pending.clear();
      return;
    }
    let processed = 0;
    for (const el of pending) {
      pending.delete(el);
      processElement(el);
      if (++processed >= 180) break;
    }
    if (pending.size > 0) {
      rafId = window.requestAnimationFrame(flushPending);
    }
  }

  function schedule(el) {
    if (!active || !el || el.nodeType !== 1 || SKIP_TAGS.has(el.tagName)) return;
    pending.add(el);
    if (!rafId) {
      rafId = window.requestAnimationFrame(flushPending);
    }
  }

  function scanTree(root) {
    if (!active || !root) return;
    if (root.nodeType === 1) schedule(root);
    const nodes = root.querySelectorAll
      ? root.querySelectorAll("div,section,main,article,header,nav,aside,footer,ul,li,form,p,span,h1,h2,h3,h4,h5,h6,td,th,table,label")
      : [];
    const limit = Math.min(nodes.length, 600);
    for (let i = 0; i < limit; i++) {
      schedule(nodes[i]);
    }
  }

  function enable() {
    if (active) return;
    active = true;
    if (document.documentElement) {
      document.documentElement.setAttribute("data-ravenous-amoled", "1");
      document.documentElement.style.colorScheme = "dark";
    }
    const startScan = () => {
      if (!active) return;
      scanTree(document.documentElement);
      if (!observer && document.documentElement) {
        observer = new MutationObserver((mutations) => {
          if (!active) return;
          for (const m of mutations) {
            if (m.type === "childList") {
              for (const n of m.addedNodes) {
                if (n.nodeType === 1) scanTree(n);
              }
            }
          }
        });
        observer.observe(document.documentElement, { childList: true, subtree: true });
      }
    };
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", startScan, { once: true });
    } else {
      startScan();
    }
  }

  function disable() {
    active = false;
    pending.clear();
    if (rafId) {
      window.cancelAnimationFrame(rafId);
      rafId = 0;
    }
    if (observer) {
      observer.disconnect();
      observer = null;
    }
    if (document.documentElement) {
      document.documentElement.removeAttribute("data-ravenous-amoled");
      document.documentElement.style.removeProperty("color-scheme");
    }
    const attrs = [
      "data-rav-amoled-bg",
      "data-rav-amoled-fg",
      "data-rav-amoled-muted",
      "data-rav-amoled-bd"
    ];
    for (const attr of attrs) {
      const nodes = document.querySelectorAll(`[${attr}]`);
      for (const n of nodes) n.removeAttribute(attr);
    }
  }

  function applyState(enabled) {
    if (enabled) enable();
    else disable();
  }

  browser.runtime.onMessage.addListener((msg) => {
    if (msg && msg.type === "ravenous-amoled-state") {
      applyState(Boolean(msg.enabled));
    }
  });

  // Sync immediately at document_start to avoid any flash
  browser.runtime.sendMessage({ type: "ravenous-amoled-query" })
    .then((resp) => {
      if (resp && resp.enabled) applyState(true);
    })
    .catch(() => {});
})();
