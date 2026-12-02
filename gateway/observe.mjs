// Fieldnote observability service: the real remote MCP gateway (server.mjs) behind request-timing middleware,
// plus an intake for the Android app's own telemetry, a live dashboard (server-sent events) and Prometheus /metrics.
// Run: node gateway/observe.mjs   (see OBSERVABILITY.md)
import { createServer } from 'node:http';
import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { gatewayHandler, permits } from './server.mjs';
import { createMetrics, instrument, deviceKey } from './metrics.mjs';

const dashboardHtml = readFileSync(new URL('./dashboard.html', import.meta.url));
// The app's own font (DM Sans, from app/src/main/res/font) and Momo (from res/drawable/momo.xml), served locally.
const assets = {
  '/assets/dm_sans.ttf': ['font/ttf', readFileSync(new URL('./assets/dm_sans.ttf', import.meta.url))],
  '/assets/momo.svg': ['image/svg+xml', readFileSync(new URL('./assets/momo.svg', import.meta.url))],
};
const ACTION = /^[A-Za-z0-9._:/ -]{1,60}$/;
const DEVICE = /^[A-Za-z0-9._-]{4,64}$/;

async function readJson(req, limit) {
  const chunks = []; let size = 0;
  for await (const chunk of req) { size += chunk.length; if (size > limit) throw Error('too large'); chunks.push(chunk); }
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

/** Validates an app telemetry batch. Returns samples to record, or throws with a reason. */
export function parseBatch(body) {
  if (!body || typeof body !== 'object') throw Error('Expected a JSON object');
  if (typeof body.device !== 'string' || !DEVICE.test(body.device)) throw Error('device must be 4-64 chars [A-Za-z0-9._-]');
  if (!Array.isArray(body.events) || body.events.length < 1 || body.events.length > 50) throw Error('events must hold 1-50 items');
  return body.events.map((e, i) => {
    if (!e || typeof e.action !== 'string' || !ACTION.test(e.action)) throw Error(`events[${i}].action is invalid`);
    const ms = Number(e.ms);
    if (!Number.isFinite(ms) || ms < 0 || ms > 600000) throw Error(`events[${i}].ms must be 0-600000`);
    const status = e.status === undefined ? 0 : Number(e.status);
    if (!Number.isInteger(status) || status < 0 || status > 599) throw Error(`events[${i}].status is invalid`);
    return { source: 'app', endpoint: 'app:' + e.action, ms, status, ok: e.ok !== false, device: body.device,
      detail: typeof e.detail === 'string' ? e.detail : undefined };
  });
}

export function observability({ config, authorize, metrics = createMetrics(), ingestKey } = {}) {
  const gateway = instrument(metrics)(gatewayHandler(config, authorize));
  const send = (res, status, type, body, extra = {}) => {
    res.writeHead(status, { 'Content-Type': type, 'Cache-Control': 'no-store', ...extra }); res.end(body);
  };
  const json = (res, status, value) => send(res, status, 'application/json', JSON.stringify(value));
  return async (req, res) => {
    const path = String(req.url).split('?')[0];
    try {
      if (req.method === 'GET' && (path === '/' || path === '/dashboard')) return send(res, 200, 'text/html; charset=utf-8', dashboardHtml);
      if (req.method === 'GET' && assets[path]) return send(res, 200, assets[path][0], assets[path][1], { 'Cache-Control': 'public, max-age=86400' });
      if (req.method === 'GET' && path === '/metrics') return send(res, 200, 'text/plain; version=0.0.4', metrics.prometheus());
      if (req.method === 'GET' && path === '/api/stats') return json(res, 200, metrics.snapshot());
      if (req.method === 'GET' && path === '/api/stream') {
        res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
        let queued;
        const push = () => { queued = undefined; res.write('data: ' + JSON.stringify(metrics.snapshot()) + '\n\n'); };
        const soon = () => { if (!queued) queued = setTimeout(push, 200); };
        push();
        const off = metrics.subscribe(soon);
        const tick = setInterval(push, 2000); // keeps the stream alive and ages the rolling windows
        req.once('close', () => { off(); clearInterval(tick); clearTimeout(queued); });
        return;
      }
      if (path === '/v1/events') {
        const reject = (status, error) => {
          metrics.record({ source: 'gateway', endpoint: 'POST /v1/events (rejected)', status, ms: 0,
            device: deviceKey(req) });
          return json(res, status, { error });
        };
        if (req.method !== 'POST') return reject(405, 'Use POST');
        if (ingestKey && req.headers['x-fieldnote-key'] !== ingestKey) return reject(401, 'Missing or wrong x-fieldnote-key');
        let samples;
        try { samples = parseBatch(await readJson(req, 65536)); } catch (e) { return reject(400, e.message); }
        samples.forEach(metrics.record);
        return json(res, 202, { accepted: samples.length });
      }
      return gateway(req, res);
    } catch {
      if (!res.headersSent) json(res, 500, { error: 'Request failed' });
    }
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const env = process.env;
  const origin = (env.PUBLIC_ORIGIN || 'http://127.0.0.1:' + (env.PORT || 8790)).replace(/\/$/, '');
  const config = { origin, issuer: env.OAUTH_ISSUER || origin + '/demo-issuer', owner: env.OAUTH_SUBJECT || 'owner',
    clientId: env.OAUTH_CLIENT_ID || 'assistant', phoneKey: env.PHONE_KEY || randomBytes(24).toString('hex') };
  let authorize;
  if (env.OAUTH_INTROSPECTION_URL) {
    const encode = s => new URLSearchParams({ x: s }).toString().slice(2);
    const basic = Buffer.from(encode(env.INTROSPECTION_CLIENT_ID) + ':' + encode(env.INTROSPECTION_SECRET)).toString('base64');
    authorize = async token => {
      const r = await fetch(env.OAUTH_INTROSPECTION_URL, { method: 'POST', redirect: 'error', signal: AbortSignal.timeout(5000),
        headers: { Authorization: 'Basic ' + basic }, body: new URLSearchParams({ token }) });
      return r.ok && permits(await r.json(), config);
    };
  } else {
    // No OAuth server configured: accept one assistant token from the environment (or none at all).
    const token = env.ASSISTANT_TOKEN || '';
    authorize = async given => token.length >= 16 && given === token;
  }
  const server = createServer(observability({ config, authorize, ingestKey: env.INGEST_KEY }));
  server.listen(Number(env.PORT || 8790), env.HOST || '127.0.0.1', () =>
    console.log(`Fieldnote observability on http://${env.HOST || '127.0.0.1'}:${server.address().port}/dashboard (origin ${origin})`));
}
