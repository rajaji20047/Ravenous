(() => {
  let port;
  function displayName(anchor) {
    let params;
    try {
      params = new URL(anchor.href).searchParams;
      const name = params.getAll('dn').map(value => value.trim()).find(Boolean);
      if (name) return name.slice(0, 160);
    } catch (_) { /* Fall back to the page label for malformed links. */ }
    const label = (anchor.textContent || '').trim() || (anchor.title || '').trim();
    if (label) return label.slice(0, 160);
    const hash = params?.getAll('xt').find(value => /^urn:bt(?:ih|mh):/i.test(value))
      ?.replace(/^urn:bt(?:ih|mh):/i, '');
    return hash ? `Torrent ${hash}`.slice(0, 160) : 'Magnet link';
  }
  function connect() {
    try {
      port = browser.runtime.connectNative('ravenousTorrent');
      port.onMessage.addListener(message => {
        if (message.action !== 'scan') return;
        const links = [...document.querySelectorAll('a[href]')]
          .filter(a => a.href.toLowerCase().startsWith('magnet:?'))
          .map(a => ({url:a.href, title:displayName(a)}));
        const unique = [...new Map(links.map(a => [a.url,a])).values()].slice(0,100);
        port.postMessage({links: unique});
      });
      port.onDisconnect.addListener(() => setTimeout(connect, 1200));
    } catch (_) { setTimeout(connect,1200); }
  }
  connect();
})();
