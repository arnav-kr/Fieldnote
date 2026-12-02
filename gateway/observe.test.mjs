import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { createMetrics, percentile, failed } from './metrics.mjs';
import { observability, parseBatch } from './observe.mjs';

test('nearest-rank percentiles', () => {
  const values = Array.from({ length: 100 }, (_, i) => i + 1); // 1..100, shuffled order must not matter
  values.reverse();
  assert.equal(percentile(values, 50), 50);
  assert.equal(percentile(values, 95), 95);
  assert.equal(percentile(values, 99), 99);
  assert.equal(percentile(values, 100), 100);
  assert.equal(percentile([7], 95), 7);
  assert.equal(percentile([], 95), 0);
  assert.equal(percentile([10, 20, 30, 40], 95), 40);
  assert.equal(percentile([10, 20, 30, 40], 50), 20);
});

test('failure rule: 4xx/5xx or ok=false', () => {
  assert.equal(failed({ status: 200 }), false);
  assert.equal(failed({ status: 404 }), true);
  assert.equal(failed({ status: 503 }), true);
  assert.equal(failed({ status: 0, ok: false }), true);
  assert.equal(failed({ status: 0, ok: true }), false);
});

test('rolling windows, error rate, active devices and buckets', () => {
  let t = 10 * 60_000 * 1000;
  const m = createMetrics({ now: () => t });
  m.record({ endpoint: 'GET /a', status: 200, ms: 100, device: 'd1', ts: t - 6 * 60_000 }); // outside 5-min and 1-min windows
  m.record({ endpoint: 'GET /a', status: 200, ms: 10, device: 'd2', ts: t - 30_000 });
  m.record({ endpoint: 'POST /b', status: 500, ms: 30, device: 'd2', ts: t - 10_000 });
  m.record({ endpoint: 'app:chat', source: 'app', ok: false, ms: 50, device: 'd3', ts: t - 5_000 });
  const s = m.snapshot();
  assert.equal(s.totals.requests, 4);
  assert.equal(s.totals.errors, 2);
  assert.equal(s.totals.errorRate, 50);
  assert.equal(s.requestsPerMinute, 3);
  assert.equal(s.lastFiveMinutes.requests, 3);
  assert.equal(s.lastFiveMinutes.avgMs, 30);
  assert.equal(s.lastFiveMinutes.p95Ms, 50);
  assert.equal(s.activeDevices, 2); // d1 was last seen 6 minutes ago
  assert.equal(s.buckets.length, 30);
  assert.equal(s.buckets.reduce((n, b) => n + b.requests, 0), 4);
  assert.equal(s.endpoints.find(e => e.endpoint === 'GET /a').requests, 2);
  t += 31 * 60_000; // everything ages out of the 30-minute window; totals keep counting since start
  const later = m.snapshot();
  assert.equal(later.requestsPerMinute, 0);
  assert.equal(later.endpoints.length, 0);
  assert.equal(later.totals.requests, 4);
  assert.match(m.prometheus(), /fieldnote_requests_total 4/);
});

test('telemetry batches are validated', () => {
  assert.equal(parseBatch({ device: 'install-1234', events: [{ action: 'momo.chat', ms: 812, ok: true, status: 200 }] })[0].endpoint, 'app:momo.chat');
  for (const bad of [null, {}, { device: 'x', events: [{ action: 'a', ms: 1 }] }, { device: 'abcd', events: [] },
    { device: 'abcd', events: [{ action: 'a', ms: -1 }] }, { device: 'abcd', events: [{ action: '<script>', ms: 1 }] }])
    assert.throws(() => parseBatch(bad));
});

test('gateway traffic and app events reach the dashboard data end to end', async t => {
  const config = { origin: 'https://fieldnote.example', issuer: 'https://id.example', owner: 'o', clientId: 'c', phoneKey: 'phone-test-key' };
  const metrics = createMetrics();
  const server = createServer(observability({ config, authorize: async tok => tok === 'assistant-key', metrics }));
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => server.close());
  const url = 'http://127.0.0.1:' + server.address().port;
  assert.equal((await fetch(url + '/.well-known/oauth-protected-resource/mcp')).status, 200);
  assert.equal((await fetch(url + '/mcp', { method: 'POST', body: '{}' })).status, 401);
  assert.equal((await fetch(url + '/mcp', { method: 'POST', headers: { Authorization: 'Bearer assistant-key' },
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list' }) })).status, 503); // no phone connected
  assert.equal((await fetch(url + '/v1/events', { method: 'POST', body: JSON.stringify({ device: 'phone-abcd',
    events: [{ action: 'momo.chat', ms: 900, ok: true, status: 200 }, { action: 'sync', ms: 1200, ok: false }] }) })).status, 202);
  assert.equal((await fetch(url + '/v1/events', { method: 'POST', body: 'nope' })).status, 400);
  await new Promise(r => setTimeout(r, 20));
  const s = await (await fetch(url + '/api/stats')).json();
  assert.equal(s.totals.requests, 6); // 3 gateway + 2 app events + 1 rejected batch; dashboard reads aren't counted
  assert.equal(s.totals.errors, 4);
  assert.equal(s.activeDevices, 2);  // this test client (gateway + rejected batch) and phone-abcd
  assert.ok(s.endpoints.some(e => e.endpoint === 'app:momo.chat'));
  const prom = await (await fetch(url + '/metrics')).text();
  assert.match(prom, /fieldnote_request_errors_total 4/);
  const html = await (await fetch(url + '/dashboard')).text();
  assert.match(html, /EventSource\('\/api\/stream'\)/);
});
