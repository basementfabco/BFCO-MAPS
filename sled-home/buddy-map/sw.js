// Keeps a copy of the app itself on the device so it opens straight away, with or without signal.
// Map pictures and trails are saved separately by the app, not here.
// The saved copy is shown at once and a fresh copy is fetched quietly for next time,
// so a weak signal never holds up opening the app. An update shows the second time the app is opened.
const CACHE = 'buddy-map-v110';
self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(['./', 'index.html', 'manifest.json', 'icon-192.png', 'icon-512.png', '../cardo/cardo.js', 'veh/v1.webp', 'veh/v2.webp', 'veh/v3.webp', 'veh/v4.webp', 'veh/v5.webp', 'veh/v6.webp', 'veh/v1t.webp', 'veh/v2t.webp', 'veh/v3t.webp', 'veh/v4t.webp', 'veh/v5t.webp', 'veh/v6t.webp'])).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys()
    .then((keys) => Promise.all(keys.filter((k) => k.indexOf('buddy-map-') === 0 && k !== CACHE).map((k) => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET') return;
  const u = new URL(e.request.url);
  if (u.hostname === 'fonts.googleapis.com' || u.hostname === 'fonts.gstatic.com' || ((u.hostname === 'cdn.jsdelivr.net' || u.hostname === 'unpkg.com') && /maplibre-gl/.test(u.pathname))) {     // lettering for the chosen look: keep it once fetched, so it also shows with no signal
    e.respondWith(caches.match(e.request.url).then((hit) => hit || fetch(e.request).then((res) => {
      if (res && (res.ok || res.type === 'opaque')) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(e.request.url, copy)).catch(() => {}); }
      return res;
    })));
    return;
  }
  if (u.origin !== self.location.origin) return;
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
