// Request metrics for the observability dashboard. Every sample is a real request handled by the gateway
// or a real operation reported by the Fieldnote app through POST /v1/events. Nothing is generated here.
import { createHash } from 'node:crypto';

const MINUTE = 60_000;

/** Nearest-rank percentile (p in 0..100) of an unsorted list of numbers; 0 for an empty list. */
export function percentile(values, p) {
  if (!values.length) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const rank = Math.ceil((p / 100) * sorted.length);
  return sorted[Math.min(sorted.length, Math.max(1, rank)) - 1];
}

const mean = values => values.length ? values.reduce((a, b) => a + b, 0) / values.length : 0;
const round = n => Math.round(n * 10) / 10;

/** A request counts as failed when its status is 4xx/5xx or the reporter marked it as not ok. */
export function failed(sample) {
  return sample.ok === false || Number(sample.status) >= 400;
}

/** Stable, anonymous device key for gateway callers that don't send x-device-id. */
export function deviceKey(req) {
  const given = req.headers['x-device-id'];
  if (typeof given === 'string' && /^[A-Za-z0-9._-]{4,64}$/.test(given)) return given;
  const ip = String(req.headers['cf-connecting-ip'] || req.headers['x-forwarded-for'] || req.socket?.remoteAddress || '').split(',')[0].trim();
  return 'web-' + createHash('sha256').update(ip + '|' + (req.headers['user-agent'] || '')).digest('hex').slice(0, 10);
}

export function createMetrics({ windowMs = 30 * MINUTE, activeMs = 5 * MINUTE, maxSamples = 100_000, now = Date.now } = {}) {
  const samples = [];
  const listeners = new Set();
  const started = now();
  let total = 0, errors = 0;

  function prune(t) {
    while (samples.length && (samples[0].ts < t - windowMs || samples.length > maxSamples)) samples.shift();
  }

  function record(input) {
    const sample = {
      ts: Number.isFinite(input.ts) ? input.ts : now(),
      source: input.source === 'app' ? 'app' : 'gateway',
      endpoint: String(input.endpoint || 'unknown').slice(0, 80),
      status: Number(input.status) || 0,
      ok: input.ok,
      ms: Math.max(0, Number(input.ms) || 0),
      device: String(input.device || 'unknown').slice(0, 64),
      detail: input.detail ? String(input.detail).slice(0, 120) : undefined,
    };
    sample.failed = failed(sample);
    samples.push(sample);
    total++;
    if (sample.failed) errors++;
    prune(now());
    for (const listener of listeners) listener(sample);
    return sample;
  }

  function stats(list) {
    const ms = list.map(s => s.ms);
    const bad = list.filter(s => s.failed).length;
    return { requests: list.length, errors: bad, errorRate: list.length ? round((bad / list.length) * 100) : 0,
      avgMs: round(mean(ms)), p50Ms: round(percentile(ms, 50)), p95Ms: round(percentile(ms, 95)), p99Ms: round(percentile(ms, 99)) };
  }

  function snapshot() {
    const t = now();
    prune(t);
    const lastMinute = samples.filter(s => s.ts > t - MINUTE);
    const lastFive = samples.filter(s => s.ts > t - activeMs);
    const currentMinute = Math.floor(t / MINUTE) * MINUTE;
    const buckets = [];
    for (let i = 29; i >= 0; i--) {
      const from = currentMinute - i * MINUTE;
      buckets.push({ minute: from, ...stats(samples.filter(s => s.ts >= from && s.ts < from + MINUTE)) });
    }
    const devices = new Map();
    for (const s of lastFive) devices.set(s.device, { device: s.device, source: s.source, lastSeen: s.ts });
    const byEndpoint = new Map();
    for (const s of samples) {
      if (!byEndpoint.has(s.endpoint)) byEndpoint.set(s.endpoint, []);
      byEndpoint.get(s.endpoint).push(s);
    }
    const endpoints = [...byEndpoint].map(([endpoint, list]) => ({ endpoint, source: list[0].source, ...stats(list) }))
      .sort((a, b) => b.requests - a.requests);
    return {
      now: t, startedAt: started, windowMinutes: windowMs / MINUTE,
      requestsPerMinute: lastMinute.length,
      totals: { requests: total, errors, errorRate: total ? round((errors / total) * 100) : 0 },
      lastMinute: stats(lastMinute),
      lastFiveMinutes: stats(lastFive),
      activeDevices: devices.size,
      devices: [...devices.values()].sort((a, b) => b.lastSeen - a.lastSeen),
      buckets, endpoints,
      recent: samples.slice(-60).reverse(),
    };
  }

  /** Prometheus text exposition format. */
  function prometheus() {
    const s = snapshot();
    const lines = [];
    const metric = (name, type, help, rows) => {
      lines.push(`# HELP ${name} ${help}`, `# TYPE ${name} ${type}`);
      for (const [labels, value] of rows) lines.push(`${name}${labels} ${value}`);
    };
    const esc = v => String(v).replace(/\\/g, '\\\\').replace(/"/g, '\\"');
    const ep = e => `{endpoint="${esc(e.endpoint)}",source="${e.source}"}`;
    metric('fieldnote_requests_total', 'counter', 'Requests observed since the collector started.', [['', s.totals.requests]]);
    metric('fieldnote_request_errors_total', 'counter', 'Failed requests (4xx/5xx or reported failure) since start.', [['', s.totals.errors]]);
    metric('fieldnote_requests_per_minute', 'gauge', 'Requests in the last 60 seconds.', [['', s.requestsPerMinute]]);
    metric('fieldnote_error_rate_percent', 'gauge', 'Error rate over the last 5 minutes.', [['', s.lastFiveMinutes.errorRate]]);
    metric('fieldnote_latency_ms', 'gauge', 'Latency over the last 5 minutes.', [
      ['{stat="avg"}', s.lastFiveMinutes.avgMs], ['{stat="p50"}', s.lastFiveMinutes.p50Ms],
      ['{stat="p95"}', s.lastFiveMinutes.p95Ms], ['{stat="p99"}', s.lastFiveMinutes.p99Ms]]);
    metric('fieldnote_active_devices', 'gauge', 'Devices seen in the last 5 minutes.', [['', s.activeDevices]]);
    metric('fieldnote_endpoint_requests', 'gauge', 'Requests per endpoint in the window.', s.endpoints.map(e => [ep(e), e.requests]));
    metric('fieldnote_endpoint_errors', 'gauge', 'Errors per endpoint in the window.', s.endpoints.map(e => [ep(e), e.errors]));
    metric('fieldnote_endpoint_p95_ms', 'gauge', 'P95 latency per endpoint in the window.', s.endpoints.map(e => [ep(e), e.p95Ms]));
    return lines.join('\n') + '\n';
  }

  return { record, snapshot, prometheus, subscribe: fn => { listeners.add(fn); return () => listeners.delete(fn); } };
}

/** Middleware: times every request through `handler` and records method, route, status, duration and device. */
export function instrument(metrics, route = req => req.method + ' ' + String(req.url).split('?')[0]) {
  return handler => (req, res) => {
    const start = process.hrtime.bigint();
    let done = false;
    const finish = aborted => {
      if (done) return;
      done = true;
      metrics.record({ source: 'gateway', endpoint: route(req), status: aborted && !res.writableEnded ? 499 : res.statusCode,
        ms: Number(process.hrtime.bigint() - start) / 1e6, device: deviceKey(req) });
    };
    res.once('finish', () => finish(false));
    res.once('close', () => finish(true));
    return handler(req, res);
  };
}
