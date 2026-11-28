import { getStore } from '@netlify/blobs';
import { handle } from '../../lib/core.mjs';

// Web addresses allowed to use this service from a browser.
const ALLOWED = ['https://bfcomaps.com', 'https://www.bfcomaps.com', 'https://bfcomaps.netlify.app'];

function cors(origin) {
  const ok = ALLOWED.includes(origin) || /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin || '');
  return { 'Access-Control-Allow-Origin': ok ? origin : ALLOWED[0], 'Access-Control-Allow-Methods': 'POST, OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type', 'Vary': 'Origin', 'Cache-Control': 'no-store' };
}

export default async (req) => {
  const headers = cors(req.headers.get('origin'));
  if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers });
  if (req.method !== 'POST') return Response.json({ ok: true, service: 'BFCO ride service' }, { headers });
  let body;
  try { const raw = await req.text(); if (raw.length > 8000) throw new Error('too big'); body = JSON.parse(raw); }
  catch (e) { return Response.json({ ok: false, why: 'Bad request.' }, { status: 400, headers }); }
  const blobs = getStore({ name: 'rides', consistency: 'strong' });
  const store = {
    get: (k) => blobs.get(k, { type: 'json' }),
    setJSON: (k, v) => blobs.setJSON(k, v),
    list: (o) => blobs.list(o),
    delete: (k) => blobs.delete(k),
  };
  try { const out = await handle(store, body); return Response.json(out.json, { status: out.status, headers }); }
  catch (e) { return Response.json({ ok: false, why: 'The ride service had a problem. Try again shortly.' }, { status: 500, headers }); }
};

export const config = { path: '/api/ride' };
