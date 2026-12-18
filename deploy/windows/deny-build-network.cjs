// Supplement to the OS outbound firewall rules used by the offline build script.
const deny = () => { throw new Error('Offline build: network access denied'); };
const net = require('node:net'); net.Socket.prototype.connect = deny;
net.connect = deny; net.createConnection = deny;
require('node:tls').connect = deny;
for (const name of ['node:http', 'node:https']) {
  const mod = require(name); mod.request = deny; mod.get = deny;
}
require('node:dgram').createSocket = deny;
const dns = require('node:dns');
for (const key of Object.keys(dns)) if (key === 'lookup' || key.startsWith('resolve')) dns[key] = deny;
for (const key of Object.keys(dns.promises)) if (key === 'lookup' || key.startsWith('resolve')) dns.promises[key] = deny;
globalThis.fetch = deny;
require('node:module').syncBuiltinESMExports();
