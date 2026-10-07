// OAuth sign-in for MCP clients (server/src/oauth.rs), as an MCP client such
// as Claude.ai's connectors goes through it: the 401 that points to the
// metadata, dynamic client registration, the consent page's actions, the
// code exchange with PKCE, refresh token rotation, revocation and the
// person's connected apps. And what is refused: bad redirect addresses, a
// request without PKCE, a wrong verifier, a code used twice (which revokes
// what it gave), another client's code, a confidential client without its
// secret, OAuth tokens anywhere but /mcp, approving with an API token.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/oauth-mcp.mjs
import {createHash, randomBytes} from 'node:crypto';
import {BASE, assert, rejects, run, step, user} from './lib-api.mjs';

const b64url = buf => buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const pkce = () => {
  const verifier = b64url(randomBytes(32));
  return {verifier, challenge: b64url(createHash('sha256').update(verifier).digest())};
};
const json = async res => ({status: res.status, headers: res.headers, body: await res.json().catch(() => null)});
const register = body => fetch(`${BASE}/oauth/register`, {method: 'POST', headers: {'content-type': 'application/json'},
  body: JSON.stringify(body)}).then(json);
const tokenCall = (form, headers = {}) => fetch(`${BASE}/oauth/token`, {method: 'POST',
  headers: {'content-type': 'application/x-www-form-urlencoded', ...headers}, body: new URLSearchParams(form)}).then(json);
const mcp = (token, method = 'tools/list') => fetch(`${BASE}/mcp`, {method: 'POST',
  headers: {'content-type': 'application/json', ...(token ? {authorization: `Bearer ${token}`} : {})},
  body: JSON.stringify({jsonrpc: '2.0', id: 1, method})});

await run('oauth for MCP', async () => {
  const ann = user('OauthAnn');
  await ann.workspace();
  const redirect = 'https://claude.ai/api/mcp/auth_callback';
  let client;
  const request = (p = pkce(), extra = {}) => ({client_id: client, redirect_uri: redirect, response_type: 'code',
    code_challenge: p.challenge, code_challenge_method: 'S256', state: 'xyz', scope: 'files members', resource: `${BASE}/mcp`, ...extra});
  // Ann allows the app; answers the code from the redirect.
  const authorize = async (p = pkce(), who = ann) => {
    const {'redirect-url': url} = await who.call('oauth.approve', request(p));
    const u = new URL(url);
    assert.equal(`${u.origin}${u.pathname}`, redirect);
    assert.equal(u.searchParams.get('state'), 'xyz');
    assert.equal(u.searchParams.get('iss'), BASE);
    return {code: u.searchParams.get('code'), verifier: p.verifier};
  };
  const exchange = ({code, verifier}, extra = {}) =>
    tokenCall({grant_type: 'authorization_code', code, code_verifier: verifier, redirect_uri: redirect, client_id: client, ...extra});

  await step('the MCP endpoint points a client without a token to the metadata', async () => {
    const res = await mcp(null);
    assert.equal(res.status, 401);
    assert.equal(res.headers.get('www-authenticate'), `Bearer resource_metadata="${BASE}/.well-known/oauth-protected-resource/mcp"`);
    const prm = await json(await fetch(`${BASE}/.well-known/oauth-protected-resource/mcp`));
    assert.equal(prm.body.resource, `${BASE}/mcp`);
    assert.deepEqual(prm.body.authorization_servers, [BASE]);
    const as = await json(await fetch(`${BASE}/.well-known/oauth-authorization-server`));
    assert.equal(as.body.issuer, BASE);
    assert.equal(as.body.authorization_endpoint, `${BASE}/oauth`);
    assert.equal(as.body.token_endpoint, `${BASE}/oauth/token`);
    assert.equal(as.body.registration_endpoint, `${BASE}/oauth/register`);
    assert.deepEqual(as.body.code_challenge_methods_supported, ['S256']);
  });

  await step('a client registers itself; unsafe redirect addresses are refused', async () => {
    for (const bad of ['javascript:alert(1)', 'http://evil.example/cb', 'https://x.example/cb#f', 'data:text/html,x']) {
      assert.equal((await register({client_name: 'Bad', redirect_uris: [bad]})).body.error, 'invalid_redirect_uri', bad);
    }
    const r = await register({client_name: 'Claude', redirect_uris: [redirect], grant_types: ['authorization_code', 'refresh_token'],
      token_endpoint_auth_method: 'none'});
    assert.equal(r.status, 201);
    assert.match(r.body.client_id, /^mcp-[0-9a-f]{32}$/);
    assert.equal(r.body.client_secret, undefined);
    client = r.body.client_id;
  });

  await step('the consent page checks the request before showing it', async () => {
    const info = await ann.call('oauth.get-client-name', request());
    assert.equal(info['client-name'], 'Claude');
    assert.equal(info['redirect-domain'], 'claude.ai');
    assert.deepEqual(info['granted-scopes'], ['files', 'members']);
    await rejects(ann.call('oauth.get-client-name', request(pkce(), {redirect_uri: 'https://evil.example/cb'})), 400, 'invalid-request');
    await rejects(ann.call('oauth.get-client-name', request(pkce(), {code_challenge_method: 'plain'})), 400, 'invalid-request');
    await rejects(ann.call('oauth.get-client-name', request(pkce(), {client_id: 'mcp-nope'})), 400, 'invalid-request');
    await rejects(ann.call('oauth.get-client-name', request(pkce(), {resource: 'https://elsewhere.example/mcp'})), 400, 'invalid-request');
    // Denying sends the person back with access_denied.
    const {'redirect-url': denied} = await ann.call('oauth.deny', request());
    assert.equal(new URL(denied).searchParams.get('error'), 'access_denied');
  });

  let tokens;
  await step('the code and its verifier give an access token for the MCP endpoint only', async () => {
    const wrong = await authorize();
    assert.equal((await exchange({...wrong, verifier: pkce().verifier})).body.error, 'invalid_grant');
    const grant = await authorize();
    const res = await exchange(grant);
    assert.equal(res.status, 200, JSON.stringify(res.body));
    assert.equal(res.headers.get('cache-control'), 'no-store');
    tokens = res.body;
    assert.equal(tokens.token_type, 'Bearer');
    assert.equal(tokens.expires_in, 3600);
    const list = await mcp(tokens.access_token);
    assert.equal(list.status, 200);
    assert.ok((await list.json()).result.tools.some(t => t.name === 'list_workspaces'));
    const api = await fetch(`${BASE}/api/account.get-user`, {method: 'POST', headers: {authorization: `Bearer ${tokens.access_token}`,
      'content-type': 'application/json'}, body: '{}'});
    assert.equal(api.status, 401, 'an OAuth token is for /mcp only');
    // The same code a second time: refused, and what it gave is revoked.
    assert.equal((await exchange(grant)).body.error, 'invalid_grant');
    assert.equal((await mcp(tokens.access_token)).status, 401);
  });

  await step('refresh tokens rotate; another client can\'t use a code or token', async () => {
    tokens = (await exchange(await authorize())).body;
    const other = (await register({client_name: 'Other', redirect_uris: [redirect]})).body.client_id;
    const stolen = await authorize();
    assert.equal((await exchange(stolen, {client_id: other})).body.error, 'invalid_grant');
    assert.equal((await tokenCall({grant_type: 'refresh_token', refresh_token: tokens.refresh_token, client_id: other})).body.error, 'invalid_grant');
    // The failed try spent nothing that belongs to the right client… except the stolen code itself.
    const fresh = await tokenCall({grant_type: 'refresh_token', refresh_token: tokens.refresh_token, client_id: client});
    assert.equal(fresh.status, 200, JSON.stringify(fresh.body));
    assert.equal((await tokenCall({grant_type: 'refresh_token', refresh_token: tokens.refresh_token, client_id: client})).body.error,
      'invalid_grant', 'a refresh token works once');
    assert.equal((await mcp(fresh.body.access_token)).status, 200);
    tokens = fresh.body;
  });

  await step('the person sees the app among their connected apps and removes it', async () => {
    const {installations} = await ann.call('installations.get');
    const mine = installations.filter(i => i['client-name'] === 'Claude');
    assert.equal(mine.length, 1, 'one connection per app');
    assert.ok(mine[0]['last-used']);
    await ann.call('installations.remove', {'installation-id': mine[0]['installation-id']});
    assert.equal((await mcp(tokens.access_token)).status, 401);
    assert.equal((await tokenCall({grant_type: 'refresh_token', refresh_token: tokens.refresh_token, client_id: client})).body.error, 'invalid_grant');
    await rejects(ann.call('installations.remove', {'installation-id': mine[0]['installation-id']}), 404);
    // Someone else can't see or remove Ann's.
    const bo = user('OauthBo');
    assert.deepEqual((await bo.call('installations.get')).installations, []);
  });

  await step('revoking a refresh token ends the connection', async () => {
    tokens = (await exchange(await authorize())).body;
    const res = await fetch(`${BASE}/oauth/revoke`, {method: 'POST', headers: {'content-type': 'application/x-www-form-urlencoded'},
      body: new URLSearchParams({token: tokens.refresh_token, client_id: client})});
    assert.equal(res.status, 200);
    assert.equal((await mcp(tokens.access_token)).status, 401);
  });

  await step('a confidential client needs its secret; an API token can\'t approve apps', async () => {
    const r = (await register({client_name: 'Server app', redirect_uris: [redirect], token_endpoint_auth_method: 'client_secret_post'})).body;
    assert.ok(r.client_secret);
    const saved = client;
    client = r.client_id;
    const grant = await authorize();
    assert.equal((await exchange(grant)).status, 401, 'no secret');
    const grant2 = await authorize();
    const basic = Buffer.from(`${client}:${r.client_secret}`).toString('base64');
    const ok = await tokenCall({grant_type: 'authorization_code', code: grant2.code, code_verifier: grant2.verifier, redirect_uri: redirect},
      {authorization: `Basic ${basic}`});
    assert.equal(ok.status, 200, JSON.stringify(ok.body));
    client = saved;
    const w = (await ann.call('account.get-user')).workspaces[0]['workspace-id'];
    const {token} = await ann.call('account.create-api-token', {'workspace-id': w, name: 'script'});
    const res = await fetch(`${BASE}/api/oauth.approve`, {method: 'POST', headers: {authorization: `Bearer ${token}`, 'content-type': 'application/json'},
      body: JSON.stringify({params: request()})});
    assert.equal(res.status, 403);
  });
});
