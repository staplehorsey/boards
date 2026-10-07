// One version for every target (docs/DISTRIBUTION.md, "Version handshake"):
// the root package.json's, plus the git commit when there is one. The
// protocol number lives in src/cljs/app/version.cljs and must match the
// server's (server/src/version.rs).
import {execFileSync} from 'node:child_process';
import {readFile} from 'node:fs/promises';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);

function commit() {
  try {
    return execFileSync('git', ['rev-parse', '--short=12', 'HEAD'], {cwd: ROOT, stdio: ['ignore', 'pipe', 'ignore']}).toString().trim();
  } catch {
    return null;
  }
}

export async function buildInfo() {
  const pkg = JSON.parse(await readFile(path.join(ROOT, 'package.json'), 'utf8'));
  const versionSource = await readFile(path.join(ROOT, 'src/cljs/app/version.cljs'), 'utf8');
  const protocol = Number(/\(def protocol (\d+)\)/.exec(versionSource)?.[1]);
  if (!protocol) throw new Error('src/cljs/app/version.cljs has no (def protocol N)');
  return {name: 'boards', version: process.env.BOARDS_VERSION || pkg.version, protocol, build: commit(), builtAt: new Date().toISOString()};
}

/** The shadow-cljs :closure-defines map (EDN) that stamps the client. */
export function closureDefines({version, build}) {
  return `{app.version/version ${JSON.stringify(version)} app.version/build ${JSON.stringify(build || '')}}`;
}
