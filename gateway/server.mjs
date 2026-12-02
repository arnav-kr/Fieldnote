import { createServer } from 'node:http';
import { createHash, randomUUID, timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';

function sameSecret(a, b) {
  const digest = value => createHash('sha256').update(value).digest();
  return timingSafeEqual(digest(a), digest(b));
}

async function body(request, limit) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > limit) throw new Error('Body too large');
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

/** The gateway's request handler, so it can be mounted behind observability middleware (see observe.mjs). */
export function gatewayHandler(config, authorize) {
  let poll;
  let pending;
  function json(response, status, value) {
    response.writeHead(status, {'Content-Type':'application/json', 'Cache-Control':'no-store'});
    response.end(value === undefined ? undefined : JSON.stringify(value));
  }
  return async (req, res) => {
    try {
      const path = req.url;
      const auth = req.headers.authorization || '';
      const token = auth.startsWith('Bearer ') ? auth.slice(7) : '';
      const metadata = '/.well-known/oauth-protected-resource/mcp';
      if (req.method === 'GET' && path === metadata) {
        return json(res, 200, {resource:config.origin+'/mcp',authorization_servers:[config.issuer],
          scopes_supported:['fieldnote.read'],bearer_methods_supported:['header']});
      }
      if (req.method !== 'POST') return json(res, 405);
      if (path === '/phone/poll' || path === '/phone/reply') {
        if (!token || !sameSecret(token, config.phoneKey)) return json(res, 401);
        if (path.endsWith('/poll')) {
          if (poll) return json(res, 409);
          poll = res;
          const timeout = setTimeout(() => json(res,204),20000);
          res.once('close', () => { clearTimeout(timeout); if (poll === res) poll = undefined; });
          return;
        }
        const reply = await body(req, 2 * 1024 * 1024);
        if (!pending || reply.ticket !== pending.ticket) return json(res, 410);
        if (![200,202,400,401,403].includes(reply.status)) return json(res, 400);
        json(pending.response,reply.status,reply.body ?? undefined);
        pending = undefined;
        return json(res,204);
      }
      if (path !== '/mcp') return json(res,404);
      if (req.headers.origin && req.headers.origin !== config.origin) return json(res,403);
      if (!token || !await authorize(token)) {
        res.setHeader('WWW-Authenticate','Bearer resource_metadata="'+config.origin+metadata+'"');
        return json(res,401);
      }
      const rpc = await body(req,32768);
      if (!rpc || rpc.jsonrpc !== '2.0' || typeof rpc.method !== 'string') return json(res,400);
      if (!poll || pending) {
        res.setHeader('Retry-After','2');
        return json(res,503,{error: pending ? 'Phone busy' : 'Phone unavailable'});
      }
      const ticket = randomUUID();
      pending = {ticket,response:res};
      const timeout = setTimeout(() => json(res,504,{error:'Phone timed out'}),25000);
      res.once('close', () => { clearTimeout(timeout); if (pending?.ticket === ticket) pending = undefined; });
      const phone = poll;
      poll = undefined;
      json(phone,200,{ticket,request:rpc});
    } catch {
      if (!res.headersSent) json(res,400,{error:'Request failed'});
    }
  };
}

export function gateway(config, authorize, observe) {
  const handler = gatewayHandler(config, authorize);
  return createServer(observe ? observe(handler) : handler);
}

export function permits(claims, config) {
  return claims.active === true && claims.iss === config.issuer && claims.sub === config.owner &&
    claims.client_id === config.clientId && Number(claims.exp) > Date.now()/1000 &&
    [claims.aud].flat().includes(config.origin+'/mcp') &&
    typeof claims.scope === 'string' && claims.scope.split(' ').includes('fieldnote.read');
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const env = name => { if (!process.env[name]) throw Error('Missing '+name); return process.env[name]; };
  const config = {origin:env('PUBLIC_ORIGIN'),issuer:env('OAUTH_ISSUER'),owner:env('OAUTH_SUBJECT'),
    clientId:env('OAUTH_CLIENT_ID'),phoneKey:env('PHONE_KEY')};
  const introspection = env('OAUTH_INTROSPECTION_URL');
  const client = env('INTROSPECTION_CLIENT_ID');
  const secret = env('INTROSPECTION_SECRET');
  if ([config.origin,config.issuer,introspection].some(s=>new URL(s).protocol!=='https:') ||
      new URL(config.origin).origin !== config.origin || config.phoneKey.length < 32) throw Error('Invalid gateway configuration');
  const server = gateway(config,async token => {
    const encode = s => new URLSearchParams({x:s}).toString().slice(2);
    const basic = Buffer.from(encode(client)+':'+encode(secret)).toString('base64');
    const response = await fetch(introspection,{method:'POST',redirect:'error',signal:AbortSignal.timeout(5000),
      headers:{Authorization:'Basic '+basic},body:new URLSearchParams({token})});
    return response.ok && permits(await response.json(),config);
  });
  server.listen(Number(process.env.PORT || 8787),'127.0.0.1');
}
