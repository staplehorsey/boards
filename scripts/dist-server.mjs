#!/usr/bin/env node
// `npm run dist:server`: the server edition's container image
// (docs/DISTRIBUTION.md): the Rust server, the release client, Postgres and
// Caddy in one image (Dockerfile), stamped with the version.
//
//   node scripts/dist-server.mjs [--tag boards] [--platform linux/amd64,linux/arm64] [--push] [-- <docker build args>]
//
// Tags <tag>:<version> and <tag>:latest (a pre-release such as 1.2.0-beta.1
// gets <tag>:beta instead of latest). --platform with more than one platform
// or --push uses `docker buildx build` (a multi-arch image must go to a
// registry: pass --push and a --tag with the registry, e.g.
// ghcr.io/<org>/boards).
import {spawnSync} from 'node:child_process';
import path from 'node:path';
import {buildInfo} from './version.mjs';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const argv = process.argv.slice(2);
const split = argv.indexOf('--');
const args = split >= 0 ? argv.slice(0, split) : argv;
const extra = split >= 0 ? argv.slice(split + 1) : [];
const option = (name, fallback) => {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback;
};
const info = await buildInfo();
const repo = option('--tag', process.env.BOARDS_IMAGE || 'boards');
const platform = option('--platform', null);
const push = args.includes('--push');
const channel = info.version.includes('-') ? 'beta' : 'latest';
const tags = [`${repo}:${info.version}`, `${repo}:${channel}`];

const buildx = push || (platform && platform.includes(','));
const command = [
  ...(buildx ? ['buildx', 'build'] : ['build']),
  ...tags.flatMap(t => ['-t', t]),
  '--build-arg', `BOARDS_VERSION=${info.version}`,
  '--label', `org.opencontainers.image.version=${info.version}`,
  '--label', `org.opencontainers.image.title=Boards`,
  ...(info.build ? ['--label', `org.opencontainers.image.revision=${info.build}`] : []),
  ...(platform ? ['--platform', platform] : []),
  ...(push ? ['--push'] : []),
  ...extra,
  '.'
];
console.log(`docker ${command.join(' ')}`);
const result = spawnSync('docker', command, {cwd: ROOT, stdio: 'inherit'});
if (result.error) {
  console.error(`Could not run docker: ${result.error.message}`);
  process.exit(1);
}
if (result.status !== 0) process.exit(result.status ?? 1);
console.log(`\nBuilt ${tags.join(', ')}. Run it:\n  docker run -d -p 8080:8080 -v boards:/data -e PUBLIC_URL=http://localhost:8080 ${tags[0]}`);
