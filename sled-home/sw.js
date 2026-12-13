// Keeps a copy of the app itself on the device so it opens straight away, with or without signal.
// The Buddy Map app in the buddy-map folder keeps its own copy.
// The saved copy is shown at once and a fresh copy is fetched quietly for next time,
// so a weak signal never holds up opening the app. An update shows the second time the app is opened.
const CACHE = 'sled-home-v40';
self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(['./', 'index.html', 'manifest.json', 'icon-192.png', 'icon-512.png', 'music/index.html', 'cardo/index.html', 'cardo/cardo.js', 'apps/index.html', 'helper.json'])).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys()
    .then((keys) => Promise.all(keys.filter((k) => k.indexOf('sled-home-') === 0 && k !== CACHE).map((k) => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET') return;
  const u = new URL(e.request.url);
  if (u.hostname === 'fonts.googleapis.com' || u.hostname === 'fonts.gstatic.com') {     // lettering for the chosen look: keep it once fetched, so it also shows with no signal
    e.respondWith(caches.match(e.request.url).then((hit) => hit || fetch(e.request).then((res) => {
      if (res && (res.ok || res.type === 'opaque')) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(e.request.url, copy)).catch(() => {}); }
      return res;
    })));
    return;
  }
  if (u.origin !== self.location.origin || u.pathname.indexOf('/buddy-map/') >= 0) return;
  const plain = u.origin + u.pathname;                       // one saved copy per page, whatever follows the "?"
  const fresh = () => fetch(e.request).then((res) => {
    if (res && res.ok) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(plain, copy)).catch(() => {}); }
    return res;
  });
  if (/helper\.json$/.test(u.pathname)) {                    // "is there a newer helper?" must not be answered from memory
    e.respondWith(fresh().catch(() => caches.match(plain).then((hit) => hit || Response.error())));
    return;
  }
  e.respondWith(caches.match(plain).then((hit) => {
    const net = fresh().catch(() => null);
    if (hit) { e.waitUntil(net); return hit; }
    return net.then((res) => res || caches.match(new URL('index.html', self.registration.scope).href).then((h) => h || Response.error()));
  }));
});
