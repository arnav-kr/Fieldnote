import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { setTimeout as delay } from 'node:timers/promises';
import { gateway } from '../gateway/server.mjs';

const adb = promisify(execFile);
const assistant = randomUUID();
const phoneKey = randomUUID();
const server = gateway({ origin: 'https://fieldnote.example', issuer: 'https://issuer.example', phoneKey },
  async token => token === assistant);
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const port = server.address().port;
let reversed = false;
try {
  const reverse = await adb('adb', ['reverse', 'tcp:0', 'tcp:' + port]);
  const phonePort = reverse.stdout.trim();
  assert.match(phonePort, /^\d+$/);
  reversed = phonePort;
  const test = adb('adb', ['shell', 'am', 'instrument', '-w', '-e', 'gatewayPort', phonePort,
    '-e', 'pairingKey', phoneKey, '-e', 'class', 'dev.fieldnote.PhoneAcceptanceTest#physicalGatewayRoundTrip',
    'dev.fieldnote.companion.test/androidx.test.runner.AndroidJUnitRunner'], { timeout: 65000 });
  const query = async () => {
    for (let i = 0; i < 80; i++) {
      const response = await fetch('http://127.0.0.1:' + port + '/mcp', { method: 'POST',
        headers: { Authorization: 'Bearer ' + assistant, 'Content-Type': 'application/json' },
        body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list' }) });
      if (response.status === 503) { await response.text(); await delay(500); continue; }
      assert.equal(response.status, 200);
      const reply = await response.json();
      assert.equal(reply.id, 1);
      assert.equal(reply.result.tools.length, 6);
      return;
    }
    throw Error('Phone did not poll gateway');
  };
  const [instrument, client] = await Promise.allSettled([test, query()]);
  if (instrument.status === 'rejected') throw instrument.reason;
  assert.match(instrument.value.stdout, /OK \(1 test\)/);
  if (client.status === 'rejected') throw client.reason;
  console.log('Physical phone returned the tool list and revoked its grant on disconnect.');
} finally {
  if (reversed) await adb('adb', ['reverse', '--remove', 'tcp:' + reversed]);
  server.closeAllConnections();
  server.close();
}
