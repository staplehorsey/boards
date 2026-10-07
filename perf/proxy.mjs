// A simple TCP load balancer in front of several server processes: each new
// connection (HTTP or WebSocket alike) goes to the next backend, round robin;
// a backend that refuses is skipped. For trying the multi-process mode
// (perf/cluster.sh) without nginx or HAProxy, which do the same in production.
//
//   node perf/proxy.mjs <listen port> <backend host:port> [<backend> …]
import net from 'node:net';

const [port, ...backends] = process.argv.slice(2);
if (!port || !backends.length) {
  console.error('usage: node perf/proxy.mjs <port> <host:port> [<host:port> …]');
  process.exit(2);
}
const targets = backends.map(b => { const [host, p] = b.split(':'); return {host, port: +p}; });
let next = 0;

function connect(client, tries = 0) {
  const t = targets[next++ % targets.length];
  const upstream = net.connect(t.port, t.host);
  upstream.once('connect', () => {
    client.pipe(upstream).pipe(client);
    client.resume();
  });
  upstream.once('error', e => {
    if (!upstream.readyState || upstream.connecting) {
      if (tries + 1 < targets.length) return connect(client, tries + 1);
      client.destroy(e);
    } else client.destroy();
  });
  client.once('error', () => upstream.destroy());
  client.once('close', () => upstream.destroy());
  upstream.once('close', () => client.destroy());
}

net.createServer({pauseOnConnect: true}, client => connect(client)).listen(+port, '127.0.0.1', () => {
  console.log(`proxy :${port} -> ${backends.join(', ')}`);
});
