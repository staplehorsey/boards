//! Talking to Zitadel from the server: calls go to `ZITADEL_INTERNAL_URL`
//! (inside docker-compose) with the public issuer's host, which Zitadel uses
//! to pick its instance.
//!
//! On first start with a service token (env or the PAT file Zitadel writes)
//! and no client id, the server creates its project and OIDC web app in
//! Zitadel and keeps the client id and secret in `settings`.

use anyhow::{Context, Result};
use serde_json::{json, Value};

use crate::config::{Config, Zitadel};

/// A request to Zitadel at `path` (absolute URL or issuer-relative).
pub fn request(http: &reqwest::Client, z: &Zitadel, method: reqwest::Method, url: &str) -> reqwest::RequestBuilder {
    let issuer = url::Url::parse(&z.issuer).ok();
    let mut target = url.to_string();
    if let (Some(internal), Some(issuer)) = (&z.internal_url, &issuer) {
        let public_base = issuer.origin().ascii_serialization();
        if let Some(rest) = target.strip_prefix(&public_base) {
            target = format!("{}{}", internal.trim_end_matches('/'), rest);
        }
    }
    let mut req = http.request(method, target);
    if z.internal_url.is_some() {
        if let Some(host) = issuer.as_ref().and_then(|u| u.host_str().map(|h| match u.port() { Some(p) => format!("{h}:{p}"), None => h.to_string() })) {
            req = req.header(reqwest::header::HOST, host);
        }
    }
    req
}

async fn post(http: &reqwest::Client, z: &Zitadel, token: &str, path: &str, body: Value) -> Result<Value> {
    let url = format!("{}{}", z.issuer.trim_end_matches('/'), path);
    let res = request(http, z, reqwest::Method::POST, &url).bearer_auth(token).json(&body).send().await?;
    let status = res.status();
    let v: Value = res.json().await.unwrap_or(Value::Null);
    anyhow::ensure!(status.is_success(), "zitadel {path}: {status} {v}");
    Ok(v)
}

/// Fills in the client id and secret: from `settings`, or by creating the
/// app in Zitadel.
pub async fn ensure_app(db: &sqlx::PgPool, http: &reqwest::Client, config: &mut Config) -> Result<()> {
    let Some(z) = config.zitadel.as_mut() else { return Ok(()) };
    if !z.client_id.is_empty() {
        return Ok(());
    }
    let saved: Vec<(String, String)> = sqlx::query_as("SELECT key, value FROM settings WHERE key LIKE 'zitadel.%'")
        .fetch_all(db)
        .await?;
    let get = |k: &str| saved.iter().find(|(key, _)| key == k).map(|(_, v)| v.clone());
    if let (Some(id), Some(secret)) = (get("zitadel.client_id"), get("zitadel.client_secret")) {
        z.client_id = id;
        z.client_secret = secret;
        return Ok(());
    }
    let token = z.service_token.clone().context("ZITADEL_CLIENT_ID or a ZITADEL_SERVICE_TOKEN is needed")?;
    let public = config.public_url.trim_end_matches('/').to_string();
    let dev = public.starts_with("http://");
    let z2 = z.clone();
    // Another deployment (or an earlier database) may have made the project
    // already: reuse it, and add this deployment's app to it.
    let project_id = match post(http, &z2, &token, "/management/v1/projects", json!({ "name": "Boards" })).await {
        Ok(project) => project["id"].as_str().context("project id")?.to_string(),
        Err(e) if e.to_string().contains("409") => {
            let found = post(
                http,
                &z2,
                &token,
                "/management/v1/projects/_search",
                json!({ "queries": [{ "nameQuery": { "name": "Boards", "method": "TEXT_QUERY_METHOD_EQUALS" } }] }),
            )
            .await?;
            found["result"][0]["id"].as_str().context("the existing Boards project")?.to_string()
        }
        Err(e) => return Err(e),
    };
    let project_id = project_id.as_str();
    let app = post(
        http,
        &z2,
        &token,
        &format!("/management/v1/projects/{project_id}/apps/oidc"),
        json!({
            // Unique, in case an earlier install left its app here.
            "name": format!("Boards {public} {}", &crate::auth::new_secret()[..6]),
            "redirectUris": [format!("{public}/auth/callback")],
            "postLogoutRedirectUris": [public.clone()],
            "responseTypes": ["OIDC_RESPONSE_TYPE_CODE"],
            "grantTypes": ["OIDC_GRANT_TYPE_AUTHORIZATION_CODE"],
            "appType": "OIDC_APP_TYPE_WEB",
            "authMethodType": "OIDC_AUTH_METHOD_TYPE_BASIC",
            "devMode": dev,
            "accessTokenType": "OIDC_TOKEN_TYPE_BEARER",
        }),
    )
    .await?;
    let id = app["clientId"].as_str().context("client id")?.to_string();
    let secret = app["clientSecret"].as_str().unwrap_or_default().to_string();
    for (k, v) in [("zitadel.client_id", &id), ("zitadel.client_secret", &secret), ("zitadel.project_id", &project_id.to_string())] {
        sqlx::query("INSERT INTO settings (key, value) VALUES ($1, $2) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value")
            .bind(k)
            .bind(v)
            .execute(db)
            .await?;
    }
    tracing::info!(client_id = %id, "created the Boards app in Zitadel");
    z.client_id = id;
    z.client_secret = secret;
    Ok(())
}

/// Gives workspace `workspace` its own Zitadel organization, with the
/// creator (`owner_subject`, their Zitadel user id) as org owner, so each
/// workspace can set its own SSO, login policy and branding in Zitadel.
/// Best effort: without a service token, or if Zitadel refuses, the
/// workspace works without one.
pub async fn create_org(st: &crate::state::AppState, workspace: uuid::Uuid, name: &str, owner_subject: &str) {
    let Some(z) = st.config.zitadel.as_ref() else { return };
    let Some(token) = z.service_token.as_deref() else { return };
    let result: Result<String> = async {
        let org = post(&st.http, z, token, "/management/v1/orgs", json!({ "name": format!("{name} ({})", &workspace.to_string()[..8]) })).await?;
        let org_id = org["id"].as_str().context("org id")?.to_string();
        if !owner_subject.starts_with("dev:") && !owner_subject.starts_with("invited:") {
            let url = format!("{}/management/v1/orgs/me/members", z.issuer.trim_end_matches('/'));
            let res = request(&st.http, z, reqwest::Method::POST, &url)
                .bearer_auth(token)
                .header("x-zitadel-orgid", &org_id)
                .json(&json!({ "userId": owner_subject, "roles": ["ORG_OWNER"] }))
                .send()
                .await?;
            if !res.status().is_success() {
                tracing::warn!(status = %res.status(), "couldn't make the workspace owner an org owner in Zitadel");
            }
        }
        Ok(org_id)
    }
    .await;
    match result {
        Ok(org_id) => {
            let _ = sqlx::query("UPDATE workspaces SET idp_org_id = $2 WHERE workspace_id = $1")
                .bind(workspace)
                .bind(&org_id)
                .execute(&st.db)
                .await;
        }
        Err(e) => tracing::warn!(error = %e, "no Zitadel organization for the workspace"),
    }
}

/// A management API call in organization `org` with the service token.
pub async fn org_call(
    st: &crate::state::AppState,
    org: &str,
    method: reqwest::Method,
    path: &str,
    body: Option<Value>,
) -> Result<Value> {
    let z = st.config.zitadel.as_ref().context("Zitadel isn't configured")?;
    let token = z.service_token.as_deref().context("no Zitadel service token (ZITADEL_SERVICE_TOKEN)")?;
    let url = format!("{}{}", z.issuer.trim_end_matches('/'), path);
    let mut req = request(&st.http, z, method, &url).bearer_auth(token).header("x-zitadel-orgid", org);
    if let Some(b) = body {
        req = req.json(&b);
    }
    let res = req.send().await?;
    let status = res.status();
    let v: Value = res.json().await.unwrap_or(Value::Null);
    anyhow::ensure!(status.is_success(), "{}", v["message"].as_str().map(String::from).unwrap_or_else(|| format!("zitadel {path}: {status}")));
    Ok(v)
}
