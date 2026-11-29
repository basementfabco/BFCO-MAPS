// BFCO ride service: lets phones with no radio share position, messages and pins by a shared ride code.
// Kept deliberately small. Everything is deleted after a day; positions drop off after 6 hours.
//
// One request does everything:  POST { ride, id, name, node?, lat?, lon?, since?, events?: [...] }
//   -> { ok, now, riders: [{ id, name, node, icon, lat, lon, t }], events: [{ key, id, by, node, t, k, ... }] }
//
// Storage (any store with get/setJSON/list/delete, see ride.mjs):
//   <ride>/pos           one small object holding everyone's latest position (a lost update heals on the next report)
//   <ride>/e/<time>-<id>-<n>   one object per message / pin / pin removal (written once, never rewritten)

import { createHash } from 'node:crypto';

export const POS_KEEP_S = 6 * 3600;        // forget a rider's position after this long without a report
export const EVENT_KEEP_S = 24 * 3600;     // forget messages and pins after this long
const MAX_RIDERS = 60, MAX_EVENTS_OUT = 120, MAX_EVENTS_IN = 10;

const clean = (s, n) => ('' + (s == null ? '' : s)).replace(/[\u0000-\u001f]/g, ' ').trim().slice(0, n);
const okNum = (v, lo, hi) => typeof v === 'number' && isFinite(v) && v >= lo && v <= hi;
export const rideKey = (code) => createHash('sha256').update('bfco-ride:' + code).digest('hex').slice(0, 40);
export function normCode(code) { return ('' + (code || '')).toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 24); }

function cleanEvent(e) {
  if (!e || typeof e !== 'object') return null;
  if (e.k === 'msg') { const text = clean(e.text, 200); return text ? { k: 'msg', text } : null; }
  if (e.k === 'pin') {
    if (!okNum(e.lat, -90, 90) || !okNum(e.lon, -180, 180) || !okNum(e.pid, 1, 0xFFFFFFFF)) return null;
    return { k: 'pin', pid: Math.floor(e.pid), name: clean(e.name, 30) || 'Waypoint', lat: e.lat, lon: e.lon, icon: okNum(e.icon, 0, 0xFFFFFFFF) ? Math.floor(e.icon) : 0 };
  }
  if (e.k === 'track') {
    if (!okNum(e.tid, 1, 0xFFFFFFFF) || !Array.isArray(e.pts)) return null;
    const pts = e.pts.filter((q) => Array.isArray(q) && okNum(q[0], -90, 90) && okNum(q[1], -180, 180)).slice(0, 200).map((q) => [+q[0].toFixed(5), +q[1].toFixed(5)]);
    return pts.length >= 2 ? { k: 'track', tid: Math.floor(e.tid), pts } : null;
  }
  if (e.k === 'unpin') return okNum(e.pid, 1, 0xFFFFFFFF) ? { k: 'unpin', pid: Math.floor(e.pid) } : null;
  return null;
}

export async function handle(store, body, nowMs = Date.now()) {
  const now = Math.floor(nowMs / 1000);
  const code = normCode(body && body.ride);
  if (code.length < 6) return { status: 400, json: { ok: false, why: 'The ride code needs at least 6 letters or numbers.' } };
  const id = clean(body.id, 24).replace(/[^A-Za-z0-9]/g, '');
  if (id.length < 8) return { status: 400, json: { ok: false, why: 'Missing device id.' } };
  const ride = rideKey(code), name = clean(body.name, 24) || 'Rider';
  const node = okNum(body.node, 1, 0xFFFFFFFF) ? Math.floor(body.node) : 0;
  const icon = okNum(body.icon, 0, 0x10FFFF) ? Math.floor(body.icon) : 0;      // the map icon the rider picked for themselves

  // 1. positions: read, update mine, drop old ones, write back
  let pos = (await store.get(ride + '/pos')) || {};
  let changed = false;
  for (const k of Object.keys(pos)) if (now - (pos[k].t || 0) > POS_KEEP_S) { delete pos[k]; changed = true; }
  if (body.leave) { if (pos[id]) { delete pos[id]; changed = true; } }
  else if (okNum(body.lat, -90, 90) && okNum(body.lon, -180, 180) && !(body.lat === 0 && body.lon === 0)) {
    if (pos[id] || Object.keys(pos).length < MAX_RIDERS) { pos[id] = { name, node, icon, lat: +body.lat.toFixed(6), lon: +body.lon.toFixed(6), t: now }; changed = true; }
  } else if (pos[id] && (pos[id].name !== name || (pos[id].icon || 0) !== icon)) { pos[id].name = name; pos[id].icon = icon; changed = true; }
  if (changed) await store.setJSON(ride + '/pos', pos);

  // 2. my new messages / pins
  const incoming = Array.isArray(body.events) ? body.events.slice(0, MAX_EVENTS_IN) : [];
  let n = 0;
  for (const raw of incoming) {
    const e = cleanEvent(raw); if (!e) continue;
    const key = ride + '/e/' + String(nowMs).padStart(15, '0') + '-' + id + '-' + (n++);
    await store.setJSON(key, { ...e, id, by: name, node, t: now });
  }

  // 3. everything newer than what the caller has already seen
  const since = clean(body.since, 80);
  const { blobs } = await store.list({ prefix: ride + '/e/' });
  const keys = blobs.map((b) => b.key).sort();
  const oldest = ride + '/e/' + String(nowMs - EVENT_KEEP_S * 1000).padStart(15, '0');
  const stale = keys.filter((k) => k < oldest).slice(0, 20);
  await Promise.all(stale.map((k) => store.delete(k)));
  const wanted = keys.filter((k) => k >= oldest && (!since || k > ride + '/e/' + since)).slice(-MAX_EVENTS_OUT);
  const events = [];
  for (const k of wanted) { const e = await store.get(k); if (e) events.push({ key: k.slice((ride + '/e/').length), ...e }); }

  const riders = Object.keys(pos).map((k) => ({ id: k, ...pos[k] }));
  return { status: 200, json: { ok: true, now, riders, events } };
}
