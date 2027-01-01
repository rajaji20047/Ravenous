(() => {
  "use strict";

  const STORAGE_KEY = "amoledEnabled";
  let enabled = false;
  let cssRegistration = null;
  let port = null;

  async function syncCssRegistration(nextEnabled) {
    if (nextEnabled) {
      if (!cssRegistration) {
        try {
          cssRegistration = await browser.contentScripts.register({
            matches: ["http://*/*", "https://*/*"],
            css: [{ file: "amoled.css" }],
            runAt: "document_start",
            allFrames: true
          });
        } catch (_) {}
      }
    } else if (cssRegistration) {
      try {
        await cssRegistration.unregister();
      } catch (_) {}
      cssRegistration = null;
    }
  }

  async function applyToAllTabs(nextEnabled) {
    let tabs = [];
    try {
      tabs = await browser.tabs.query({});
    } catch (_) {
      return;
    }
    for (const tab of tabs) {
      if (tab.id == null) continue;
      if (nextEnabled) {
        browser.tabs.insertCSS(tab.id, {
          file: "amoled.css",
          runAt: "document_start",
          allFrames: true
        }).catch(() => {});
      } else {
        browser.tabs.removeCSS(tab.id, {
          file: "amoled.css",
          allFrames: true
        }).catch(() => {});
      }
      browser.tabs.sendMessage(tab.id, {
        type: "ravenous-amoled-state",
        enabled: nextEnabled
      }).catch(() => {});
    }
  }

  async function setEnabled(nextEnabled, persist = true) {
    const target = Boolean(nextEnabled);
    enabled = target;
    if (persist) {
      try {
        await browser.storage.local.set({ [STORAGE_KEY]: target });
      } catch (_) {}
    }
    await syncCssRegistration(target);
    await applyToAllTabs(target);
  }

  browser.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (msg && msg.type === "ravenous-amoled-query") {
      sendResponse({ enabled });
      return false;
    }
    return false;
  });

  function connectNative() {
    try {
      port = browser.runtime.connectNative("ravenousAmoled");
      port.onMessage.addListener((msg) => {
        if (msg && typeof msg.enabled === "boolean") {
          setEnabled(msg.enabled, true);
        }
      });
      port.onDisconnect.addListener(() => {
        port = null;
      });
    } catch (_) {}
  }

  // Restore last state immediately on startup, then sync with native prefs
  browser.storage.local.get(STORAGE_KEY)
    .then((res) => {
      if (res && res[STORAGE_KEY]) {
        return setEnabled(true, false);
      }
      return null;
    })
    .catch(() => {})
    .finally(() => {
      connectNative();
      browser.runtime.sendNativeMessage("ravenousAmoled", { action: "getState" })
        .then((resp) => {
          if (resp && typeof resp.enabled === "boolean") {
            setEnabled(resp.enabled, true);
          }
        })
        .catch(() => {});
    });
})();
