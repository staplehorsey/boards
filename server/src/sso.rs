//! Each workspace's sign-in settings: password sign-in on/off, require
//! two-factor sign-in, and single sign-on providers (Google, Microsoft, any
//! OpenID Connect provider, SAML), given as plain fields.
//!
//! - With built-in accounts the server signs people in with the providers
//!   itself (OpenID Connect authorization code + PKCE, as in `oidc.rs`):
//!   `GET /auth/sso/{provider-id}` → the provider → `GET /auth/sso/callback`.
//!   SAML needs Zitadel.
//! - With Zitadel, the same settings are made on the workspace's Zitadel
//!   organization (its login policy and identity providers) through the
//!   management API, so admins never open Zitadel's console.

use axum::extract::{Path, Query, State};
use axum::http::header::SET_COOKIE;
use axum::http::{HeaderMap, StatusCode};
use axum::response::Response;
use base64::Engine;
use serde::Deserialize;
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::auth::{self, new_secret, CurrentUser, SESSION_COOKIE};
use crate::config::AuthMode;
use crate::error::{ApiError, ApiResult};
use crate::oidc::{cookie, read_cookie, redirect, safe_next, urlencode};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const FLOW_COOKIE: &str = "boards_sso";
const KINDS: &[&str] = &["google", "microsoft", "oidc", "saml"];

#[derive(Clone, Debug, sqlx::FromRow)]
struct Provider {
    provider_id: Uuid,
    workspace_id: Uuid,
    kind: String,
    name: String,
    client_id: String,
    client_secret: String,
    issuer: String,
    metadata_url: String,
    allowed_domains: String,
    idp_id: Option<String>,
}

const PROVIDER_COLUMNS: &str =
    "provider_id, workspace_id, kind, name, client_id, client_secret, issuer, metadata_url, allowed_domains, idp_id";

impl Provider {
    fn domains(&self) -> Vec<String> {
        self.allowed_domains.split(',').map(|d| d.trim().trim_start_matches('@').to_lowercase()).filter(|d| !d.is_empty()).collect()
    }

    /// The OpenID Connect issuer to discover (built-in mode).
    fn issuer_url(&self) -> String {
        match self.kind.as_str() {
            "google" => "https://accounts.google.com".into(),
            "microsoft" => {
                let tenant = if self.issuer.trim().is_empty() { "organizations" } else { self.issuer.trim() };
                format!("https://login.microsoftonline.com/{tenant}/v2.0")
            }
            _ => self.issuer.trim().trim_end_matches('/').to_string(),
        }
    }

    fn to_json(&self) -> Value {
        json!({
            "provider-id": self.provider_id, "kind": self.kind, "name": self.name,
            "client-id": self.client_id, "has-secret": !self.client_secret.is_empty(),
            "issuer": self.issuer, "metadata-url": self.metadata_url,
            "allowed-domains": self.domains(), "idp-id": self.idp_id,
        })
    }
}

fn default_name(kind: &str) -> &'static str {
    match kind {
        "google" => "Google",
        "microsoft" => "Microsoft",
        "saml" => "SAML",
        _ => "Single sign-on",
    }
}

/// The sign-in methods the sign-in page offers (for `/app-config`): password
/// sign-in, and the SSO buttons (of the workspace this host serves, or of
/// every workspace on a built-in server).
pub async fn methods(st: &AppState, workspace: Option<Uuid>) -> Value {
    if st.config.auth != AuthMode::Builtin {
        return json!({ "password": false, "sso": [] });
    }
    let rows: Vec<(Uuid, String, String)> = sqlx::query_as(
        "SELECT p.provider_id, p.kind, p.name FROM sso_providers p JOIN workspaces w USING (workspace_id)
         WHERE w.deleted IS NULL AND p.kind <> 'saml' AND ($1::uuid IS NULL OR p.workspace_id = $1) ORDER BY p.created",
    )
    .bind(workspace)
    .fetch_all(&st.db)
    .await
    .unwrap_or_default();
    json!({
        "password": true,
        "sso": rows.into_iter().map(|(id, kind, name)| json!({
            "provider-id": id, "kind": kind, "name": name, "url": format!("/auth/sso/{id}"),
        })).collect::<Vec<_>>(),
    })
}

// ---- settings API

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "workspace.get-sign-in-settings" | "workspace.update-sign-in-settings" | "workspace.get-sign-in" | "workspace.update-sign-in"
    )
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn text(p: &Value, key: &str) -> Option<String> {
    p.get(key).and_then(Value::as_str).map(|s| s.trim().to_string())
}

fn domains_text(p: &Value) -> Option<String> {
    match p.get("allowed-domains") {
        Some(Value::Array(a)) => Some(a.iter().filter_map(Value::as_str).collect::<Vec<_>>().join(",")),
        Some(Value::String(s)) => Some(s.clone()),
        _ => None,
    }
}

async fn providers(st: &AppState, w: Uuid) -> ApiResult<Vec<Provider>> {
    Ok(sqlx::query_as(&format!("SELECT {PROVIDER_COLUMNS} FROM sso_providers WHERE workspace_id = $1 ORDER BY created"))
        .bind(w)
        .fetch_all(&st.db)
        .await?)
}

fn zitadel_issuer(st: &AppState) -> String {
    st.config.zitadel.as_ref().map(|z| z.issuer.trim_end_matches('/').to_string()).unwrap_or_default()
}

async fn settings(st: &AppState, w: Uuid) -> ApiResult<Value> {
    let (password, totp, org): (bool, bool, Option<String>) =
        sqlx::query_as("SELECT password_sign_in, require_2fa, idp_org_id FROM workspaces WHERE workspace_id = $1")
            .bind(w)
            .fetch_one(&st.db)
            .await?;
    let list = providers(st, w).await?;
    let builtin = st.config.auth == AuthMode::Builtin;
    let (redirect_uri, saml) = if builtin {
        (
            format!("{}/auth/sso/callback", st.config.public_url),
            json!({ "supported": false, "message": "SAML sign-in needs the Zitadel identity provider (the Platform edition, or the sso profile)." }),
        )
    } else {
        let issuer = zitadel_issuer(st);
        (
            format!("{issuer}/ui/login/login/externalidp/callback"),
            json!({ "supported": true, "acs-url": format!("{issuer}/idps/{{idp-id}}/saml/acs"),
                    "metadata-url": format!("{issuer}/idps/{{idp-id}}/saml/metadata") }),
        )
    };
    Ok(json!({
        "auth": st.config.auth.as_str(),
        "password": password,
        "require-2fa": totp,
        "providers": list.iter().map(Provider::to_json).collect::<Vec<_>>(),
        "kinds": if builtin { json!(["google", "microsoft", "oidc"]) } else { json!(KINDS) },
        // Register this as the redirect (callback) URL with the provider.
        "redirect-uri": redirect_uri,
        "saml": saml,
        "totp-supported": true,
        "zitadel-org-id": org,
    }))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    match action {
        "workspace.get-sign-in" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(&st.db, w, user, Role::Admin).await?;
            Ok(client_shape(settings(st, w).await?))
        }
        "workspace.update-sign-in" => update_client_shape(st, user, p).await,
        _ => call_settings(st, user, action, p).await,
    }
}

/// The settings as the client's Settings → Sign-in tab reads them
/// (`workspace.get-sign-in`): `password?`, `require-2fa?`, and each provider
/// with `provider` (its kind) and `enabled?`, besides the full settings.
fn client_shape(mut v: Value) -> Value {
    v["password?"] = v["password"].clone();
    v["require-2fa?"] = v["require-2fa"].clone();
    if let Some(list) = v["providers"].as_array_mut() {
        for prov in list {
            prov["provider"] = prov["kind"].clone();
            prov["enabled?"] = json!(true);
        }
    }
    v
}

/// `workspace.update-sign-in {workspace-id, password?, require-2fa?,
/// providers: [{provider, enabled?, client-id, client-secret, issuer,
/// metadata-url, name?, allowed-domains?}]}`: the client's shape, one
/// provider per kind. A provider with `enabled? false` is removed; otherwise
/// it's added, or updated when the workspace has one of that kind (an empty
/// secret keeps the old one).
async fn update_client_shape(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w: Uuid = get(p, "workspace-id")?;
    let apply = |extra: Value| {
        let mut params = json!({ "workspace-id": w });
        if let (Some(o), Value::Object(e)) = (params.as_object_mut(), extra) {
            o.extend(e);
        }
        params
    };
    for change in p.get("providers").and_then(Value::as_array).into_iter().flatten() {
        let kind = text(change, "provider").or_else(|| text(change, "kind")).unwrap_or_default();
        ws::require(&st.db, w, user, Role::Admin).await?;
        let existing: Vec<Provider> = providers(st, w).await?.into_iter().filter(|x| x.kind == kind).collect();
        let mut fields = serde_json::Map::new();
        for k in ["name", "client-id", "client-secret", "issuer", "metadata-url", "metadata-xml", "allowed-domains"] {
            if let Some(v) = change.get(k).filter(|v| !v.is_null()) {
                fields.insert(k.into(), v.clone());
            }
        }
        if change.get("enabled?").and_then(Value::as_bool) == Some(false) {
            for x in existing {
                call_settings(st, user, "workspace.update-sign-in-settings", &apply(json!({ "remove-provider": x.provider_id }))).await?;
            }
        } else if let Some(x) = existing.first() {
            fields.insert("provider-id".into(), json!(x.provider_id));
            call_settings(st, user, "workspace.update-sign-in-settings", &apply(json!({ "update-provider": fields }))).await?;
        } else {
            fields.insert("kind".into(), json!(kind));
            call_settings(st, user, "workspace.update-sign-in-settings", &apply(json!({ "add-provider": fields }))).await?;
        }
    }
    let mut rest = serde_json::Map::new();
    for (from, to) in [("password?", "password"), ("password", "password"), ("require-2fa?", "require-2fa"), ("require-2fa", "require-2fa")] {
        if let Some(b) = p.get(from).and_then(Value::as_bool) {
            rest.insert(to.into(), json!(b));
        }
    }
    Ok(client_shape(call_settings(st, user, "workspace.update-sign-in-settings", &apply(Value::Object(rest))).await?))
}

async fn call_settings(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let w: Uuid = get(p, "workspace-id")?;
    ws::require(&st.db, w, user, Role::Admin).await?;
    if action == "workspace.get-sign-in-settings" {
        return settings(st, w).await;
    }
    if user.token_workspace.is_some() {
        return Err(ApiError::Forbidden("API tokens can't change sign-in settings".into()));
    }
    let builtin = st.config.auth == AuthMode::Builtin;
    let org: Option<String> = sqlx::query_scalar("SELECT idp_org_id FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(&st.db).await?;
    let org = if builtin {
        None
    } else {
        Some(org.ok_or_else(|| ApiError::BadRequest("this workspace has no Zitadel organization to configure".into()))?)
    };

    // Providers first, so turning password sign-in off can check for one.
    if let Some(id) = p.get("remove-provider").filter(|v| !v.is_null()) {
        let id: Uuid = serde_json::from_value(id.clone()).map_err(|e| ApiError::BadRequest(format!("remove-provider: {e}")))?;
        let prov: Provider = sqlx::query_as(&format!("SELECT {PROVIDER_COLUMNS} FROM sso_providers WHERE provider_id = $1 AND workspace_id = $2"))
            .bind(id)
            .bind(w)
            .fetch_optional(&st.db)
            .await?
            .ok_or_else(|| ApiError::NotFound("provider".into()))?;
        if let (Some(org), Some(idp)) = (&org, &prov.idp_id) {
            let _ = crate::zitadel::org_call(st, org, reqwest::Method::DELETE, &format!("/management/v1/policies/login/idps/{idp}"), None).await;
            crate::zitadel::org_call(st, org, reqwest::Method::DELETE, &format!("/management/v1/idps/templates/{idp}"), None)
                .await
                .map_err(zitadel_error)?;
        }
        sqlx::query("DELETE FROM sso_providers WHERE provider_id = $1").bind(id).execute(&st.db).await?;
    }
    if let Some(a) = p.get("add-provider").filter(|v| v.is_object()) {
        // Single sign-on comes with Teams on the hosted service (every plan has it with billing off).
        if !crate::billing::sso_allowed(st, w).await? {
            return Err(ApiError::Coded(
                axum::http::StatusCode::PAYMENT_REQUIRED,
                "sso-needs-teams",
                "Single sign-on (OIDC and SAML) comes with the Teams plan.".into(),
            ));
        }
        let kind = text(a, "kind").unwrap_or_default();
        if !KINDS.contains(&kind.as_str()) {
            return Err(ApiError::BadRequest(format!("kind is one of {}", KINDS.join(", "))));
        }
        let mut prov = Provider {
            provider_id: Uuid::new_v4(),
            workspace_id: w,
            name: text(a, "name").filter(|n| !n.is_empty()).unwrap_or_else(|| default_name(&kind).into()),
            kind,
            client_id: text(a, "client-id").unwrap_or_default(),
            client_secret: text(a, "client-secret").unwrap_or_default(),
            issuer: text(a, "issuer").unwrap_or_default(),
            metadata_url: text(a, "metadata-url").unwrap_or_default(),
            allowed_domains: domains_text(a).unwrap_or_default(),
            idp_id: None,
        };
        validate(st, &prov, text(a, "metadata-xml").as_deref())?;
        if let Some(org) = &org {
            prov.idp_id = Some(zitadel_add_idp(st, org, &prov, text(a, "metadata-xml").as_deref()).await?);
        }
        sqlx::query(&format!("INSERT INTO sso_providers ({PROVIDER_COLUMNS}) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)"))
            .bind(prov.provider_id)
            .bind(w)
            .bind(&prov.kind)
            .bind(&prov.name)
            .bind(&prov.client_id)
            .bind(&prov.client_secret)
            .bind(&prov.issuer)
            .bind(&prov.metadata_url)
            .bind(&prov.allowed_domains)
            .bind(&prov.idp_id)
            .execute(&st.db)
            .await?;
    }
    if let Some(u) = p.get("update-provider").filter(|v| v.is_object()) {
        let id: Uuid = get(u, "provider-id")?;
        let mut prov: Provider = sqlx::query_as(&format!("SELECT {PROVIDER_COLUMNS} FROM sso_providers WHERE provider_id = $1 AND workspace_id = $2"))
            .bind(id)
            .bind(w)
            .fetch_optional(&st.db)
            .await?
            .ok_or_else(|| ApiError::NotFound("provider".into()))?;
        if let Some(v) = text(u, "name").filter(|v| !v.is_empty()) {
            prov.name = v;
        }
        if let Some(v) = text(u, "client-id") {
            prov.client_id = v;
        }
        // An empty or missing secret keeps the old one.
        let new_secret = text(u, "client-secret").filter(|v| !v.is_empty());
        if let Some(v) = &new_secret {
            prov.client_secret = v.clone();
        }
        if let Some(v) = text(u, "issuer") {
            prov.issuer = v;
        }
        if let Some(v) = text(u, "metadata-url") {
            prov.metadata_url = v;
        }
        if let Some(v) = domains_text(u) {
            prov.allowed_domains = v;
        }
        validate(st, &prov, text(u, "metadata-xml").as_deref())?;
        if let (Some(org), Some(idp)) = (&org, &prov.idp_id) {
            zitadel_update_idp(st, org, idp, &prov, new_secret.as_deref(), text(u, "metadata-xml").as_deref()).await?;
        }
        sqlx::query(
            "UPDATE sso_providers SET name = $2, client_id = $3, client_secret = $4, issuer = $5, metadata_url = $6, allowed_domains = $7
             WHERE provider_id = $1",
        )
        .bind(id)
        .bind(&prov.name)
        .bind(&prov.client_id)
        .bind(&prov.client_secret)
        .bind(&prov.issuer)
        .bind(&prov.metadata_url)
        .bind(&prov.allowed_domains)
        .execute(&st.db)
        .await?;
    }

    let password: Option<bool> = p.get("password").and_then(Value::as_bool);
    let require_2fa: Option<bool> = p.get("require-2fa").and_then(Value::as_bool);
    if password == Some(false) && providers(st, w).await?.iter().all(|p| builtin && p.kind == "saml") {
        return Err(ApiError::BadRequest("add a single sign-on provider before turning password sign-in off".into()));
    }
    if password.is_some() || require_2fa.is_some() {
        sqlx::query(
            "UPDATE workspaces SET password_sign_in = coalesce($2, password_sign_in), require_2fa = coalesce($3, require_2fa)
             WHERE workspace_id = $1",
        )
        .bind(w)
        .bind(password)
        .bind(require_2fa)
        .execute(&st.db)
        .await?;
        if builtin && require_2fa == Some(true) {
            // Signed-in members without 2FA must set it up before going on.
            sqlx::query(
                "UPDATE sessions SET needs_totp = true WHERE user_id IN (
                   SELECT m.user_id FROM members m JOIN users u USING (user_id)
                   WHERE m.workspace_id = $1 AND NOT u.totp_enabled AND u.password_hash IS NOT NULL)",
            )
            .bind(w)
            .execute(&st.db)
            .await?;
        }
    }
    if let Some(org) = &org {
        if password.is_some() || require_2fa.is_some() || p.get("add-provider").is_some_and(Value::is_object) {
            let (pw, mfa): (bool, bool) = sqlx::query_as("SELECT password_sign_in, require_2fa FROM workspaces WHERE workspace_id = $1")
                .bind(w)
                .fetch_one(&st.db)
                .await?;
            zitadel_login_policy(st, org, pw, mfa).await?;
        }
    }
    settings(st, w).await
}

fn validate(st: &AppState, prov: &Provider, metadata_xml: Option<&str>) -> ApiResult<()> {
    let builtin = st.config.auth == AuthMode::Builtin;
    match prov.kind.as_str() {
        "saml" if builtin => Err(ApiError::Coded(
            StatusCode::BAD_REQUEST,
            "needs-platform",
            "SAML sign-in needs the Zitadel identity provider (the Platform edition, or the sso profile). Google, Microsoft and OpenID Connect work here.".into(),
        )),
        "saml" if prov.metadata_url.is_empty() && metadata_xml.is_none_or(str::is_empty) => {
            Err(ApiError::BadRequest("SAML needs the identity provider's metadata URL (or metadata-xml)".into()))
        }
        "saml" => Ok(()),
        "oidc" if !prov.issuer.starts_with("http") => Err(ApiError::BadRequest("OpenID Connect needs the issuer URL".into())),
        _ if prov.client_id.is_empty() => Err(ApiError::BadRequest("client-id is required".into())),
        _ if prov.client_secret.is_empty() => Err(ApiError::BadRequest("client-secret is required".into())),
        _ => Ok(()),
    }
}

fn zitadel_error(e: anyhow::Error) -> ApiError {
    ApiError::Coded(StatusCode::BAD_GATEWAY, "identity-provider", format!("Zitadel: {e}"))
}

fn provider_options() -> Value {
    json!({ "isLinkingAllowed": true, "isCreationAllowed": true, "isAutoCreation": true, "isAutoUpdate": true })
}

/// The Zitadel body and path segment for a provider.
fn zitadel_idp_body(prov: &Provider, secret: Option<&str>, metadata_xml: Option<&str>) -> (&'static str, Value) {
    let scopes = json!(["openid", "profile", "email"]);
    let mut body = match prov.kind.as_str() {
        "google" => ("google", json!({ "name": prov.name, "clientId": prov.client_id, "scopes": scopes })),
        "microsoft" => {
            let tenant = match prov.issuer.trim() {
                "" | "organizations" => json!({ "tenantType": "AZURE_AD_TENANT_TYPE_ORGANISATIONS" }),
                "common" => json!({ "tenantType": "AZURE_AD_TENANT_TYPE_COMMON" }),
                "consumers" => json!({ "tenantType": "AZURE_AD_TENANT_TYPE_CONSUMERS" }),
                id => json!({ "tenantId": id }),
            };
            ("azure", json!({ "name": prov.name, "clientId": prov.client_id, "tenant": tenant, "emailVerified": true,
                               "scopes": ["openid", "profile", "email", "User.Read"] }))
        }
        "saml" => {
            let mut b = json!({ "name": prov.name, "binding": "SAML_BINDING_POST", "withSignedRequest": false });
            match metadata_xml.filter(|x| !x.is_empty()) {
                Some(xml) => b["metadataXml"] = json!(base64::engine::general_purpose::STANDARD.encode(xml)),
                None => b["metadataUrl"] = json!(prov.metadata_url),
            }
            ("saml", b)
        }
        _ => ("generic_oidc", json!({ "name": prov.name, "issuer": prov.issuer, "clientId": prov.client_id, "scopes": scopes })),
    };
    if let Some(s) = secret.filter(|s| !s.is_empty()) {
        if prov.kind != "saml" {
            body.1["clientSecret"] = json!(s);
        }
    }
    body.1["providerOptions"] = provider_options();
    body
}

async fn zitadel_add_idp(st: &AppState, org: &str, prov: &Provider, metadata_xml: Option<&str>) -> ApiResult<String> {
    zitadel_login_policy_ensure(st, org).await?;
    let (path, body) = zitadel_idp_body(prov, Some(&prov.client_secret), metadata_xml);
    let created = crate::zitadel::org_call(st, org, reqwest::Method::POST, &format!("/management/v1/idps/{path}"), Some(body))
        .await
        .map_err(zitadel_error)?;
    let id = created["id"].as_str().unwrap_or_default().to_string();
    crate::zitadel::org_call(
        st,
        org,
        reqwest::Method::POST,
        "/management/v1/policies/login/idps",
        Some(json!({ "idpId": id, "ownerType": "IDP_OWNER_TYPE_ORG" })),
    )
    .await
    .map_err(zitadel_error)?;
    Ok(id)
}

async fn zitadel_update_idp(st: &AppState, org: &str, idp: &str, prov: &Provider, secret: Option<&str>, metadata_xml: Option<&str>) -> ApiResult<()> {
    let (path, body) = zitadel_idp_body(prov, secret, metadata_xml);
    crate::zitadel::org_call(st, org, reqwest::Method::PUT, &format!("/management/v1/idps/{path}/{idp}"), Some(body))
        .await
        .map_err(zitadel_error)?;
    Ok(())
}

/// The org's login policy, made the org's own (not the instance default).
async fn zitadel_login_policy_ensure(st: &AppState, org: &str) -> ApiResult<Value> {
    let current = crate::zitadel::org_call(st, org, reqwest::Method::GET, "/management/v1/policies/login", None)
        .await
        .map_err(zitadel_error)?;
    let mut policy = current["policy"].clone();
    if let Some(o) = policy.as_object_mut() {
        o.remove("details");
        o.remove("isDefault");
        o.remove("idps");
        o.insert("allowExternalIdp".into(), json!(true));
    }
    if current["isDefault"].as_bool().unwrap_or(false) || current["policy"]["isDefault"].as_bool().unwrap_or(false) {
        crate::zitadel::org_call(st, org, reqwest::Method::POST, "/management/v1/policies/login", Some(policy.clone()))
            .await
            .map_err(zitadel_error)?;
    }
    Ok(policy)
}

async fn zitadel_login_policy(st: &AppState, org: &str, password: bool, mfa: bool) -> ApiResult<()> {
    let mut policy = zitadel_login_policy_ensure(st, org).await?;
    policy["allowUsernamePassword"] = json!(password);
    policy["forceMfa"] = json!(mfa);
    policy["allowExternalIdp"] = json!(true);
    if let Some(o) = policy.as_object_mut() {
        // Factors are managed by their own endpoints.
        o.remove("secondFactors");
        o.remove("multiFactors");
    }
    match crate::zitadel::org_call(st, org, reqwest::Method::PUT, "/management/v1/policies/login", Some(policy)).await {
        Ok(_) => Ok(()),
        // Zitadel refuses an update that changes nothing.
        Err(e) if e.to_string().contains("NotChanged") || e.to_string().contains("not changed") => Ok(()),
        Err(e) => Err(zitadel_error(e)),
    }
}

// ---- built-in sign-in with a provider

#[derive(Deserialize)]
struct Discovery {
    authorization_endpoint: String,
    token_endpoint: String,
    userinfo_endpoint: String,
    #[serde(default)]
    token_endpoint_auth_methods_supported: Vec<String>,
}

async fn discover(st: &AppState, prov: &Provider) -> ApiResult<Discovery> {
    let url = format!("{}/.well-known/openid-configuration", prov.issuer_url());
    st.http
        .get(&url)
        .send()
        .await
        .and_then(|r| r.error_for_status())
        .map_err(|e| ApiError::Coded(StatusCode::BAD_GATEWAY, "identity-provider", format!("couldn't reach {url}: {e}")))?
        .json()
        .await
        .map_err(|e| ApiError::Coded(StatusCode::BAD_GATEWAY, "identity-provider", format!("{url}: {e}")))
}

async fn provider(st: &AppState, id: Uuid) -> ApiResult<Provider> {
    sqlx::query_as(&format!(
        "SELECT {PROVIDER_COLUMNS} FROM sso_providers p WHERE provider_id = $1 AND kind <> 'saml'
           AND EXISTS (SELECT 1 FROM workspaces w WHERE w.workspace_id = p.workspace_id AND w.deleted IS NULL)"
    ))
    .bind(id)
    .fetch_optional(&st.db)
    .await?
    .ok_or_else(|| ApiError::NotFound("sign-in provider".into()))
}

#[derive(Deserialize)]
pub struct StartQuery {
    next: Option<String>,
}

/// `GET /auth/sso/{provider-id}?next=`: off to the provider.
pub async fn start(State(st): State<AppState>, Path(id): Path<Uuid>, Query(q): Query<StartQuery>) -> ApiResult<Response> {
    if st.config.auth != AuthMode::Builtin {
        return Ok(redirect("/auth/login"));
    }
    let prov = provider(&st, id).await?;
    let d = discover(&st, &prov).await?;
    let verifier = new_secret();
    let challenge = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    let state_token = new_secret();
    let mut url = url::Url::parse(&d.authorization_endpoint).map_err(|e| ApiError::Internal(e.into()))?;
    url.query_pairs_mut()
        .append_pair("response_type", "code")
        .append_pair("client_id", &prov.client_id)
        .append_pair("redirect_uri", &format!("{}/auth/sso/callback", st.config.public_url))
        .append_pair("scope", "openid email profile")
        .append_pair("state", &state_token)
        .append_pair("code_challenge", &challenge)
        .append_pair("code_challenge_method", "S256");
    if prov.kind == "google" {
        url.query_pairs_mut().append_pair("prompt", "select_account");
    }
    let flow = format!("{state_token}.{verifier}.{id}.{}", urlencode(&safe_next(q.next)));
    let mut res = redirect(url.as_str());
    res.headers_mut().append(SET_COOKIE, cookie(FLOW_COOKIE, &flow, 600, st.config.public_url.starts_with("https")));
    Ok(res)
}

#[derive(Deserialize)]
pub struct CallbackQuery {
    code: Option<String>,
    state: Option<String>,
    error: Option<String>,
    error_description: Option<String>,
}

#[derive(Deserialize)]
struct TokenResponse {
    access_token: String,
}

#[derive(Deserialize)]
struct UserInfo {
    sub: String,
    email: Option<String>,
    email_verified: Option<Value>,
    name: Option<String>,
    preferred_username: Option<String>,
}

/// Back to the sign-in form with a message.
fn sign_in_error(message: &str) -> Response {
    redirect(&format!("/auth/login?error={}", urlencode(message)))
}

/// `GET /auth/sso/callback`.
pub async fn callback(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<CallbackQuery>) -> Response {
    match finish(&st, &headers, q).await {
        Ok(res) => res,
        Err(e) => {
            tracing::warn!(error = %e, "single sign-on failed");
            let message = match e {
                ApiError::Internal(_) => "Single sign-on failed. Try again.".to_string(),
                e => e.to_string(),
            };
            let mut res = sign_in_error(&message);
            res.headers_mut().append(SET_COOKIE, cookie(FLOW_COOKIE, "", 0, st.config.public_url.starts_with("https")));
            res
        }
    }
}

async fn finish(st: &AppState, headers: &HeaderMap, q: CallbackQuery) -> ApiResult<Response> {
    if let Some(e) = q.error {
        return Err(ApiError::BadRequest(q.error_description.unwrap_or(e)));
    }
    let flow = read_cookie(headers, FLOW_COOKIE).ok_or_else(|| ApiError::BadRequest("sign-in expired, try again".into()))?;
    let parts: Vec<&str> = flow.splitn(4, '.').collect();
    let [state_token, verifier, provider_id, next] = parts[..] else {
        return Err(ApiError::BadRequest("sign-in expired, try again".into()));
    };
    if Some(state_token) != q.state.as_deref() {
        return Err(ApiError::BadRequest("sign-in state mismatch, try again".into()));
    }
    let code = q.code.ok_or_else(|| ApiError::BadRequest("the provider sent no code".into()))?;
    let prov = provider(st, provider_id.parse().map_err(|_| ApiError::BadRequest("bad sign-in state".into()))?).await?;
    let d = discover(st, &prov).await?;
    let redirect_uri = format!("{}/auth/sso/callback", st.config.public_url);
    let mut form = vec![
        ("grant_type", "authorization_code".to_string()),
        ("code", code),
        ("redirect_uri", redirect_uri),
        ("code_verifier", verifier.to_string()),
    ];
    let mut req = st.http.post(&d.token_endpoint);
    let basic_only = !d.token_endpoint_auth_methods_supported.is_empty()
        && !d.token_endpoint_auth_methods_supported.iter().any(|m| m == "client_secret_post");
    if basic_only {
        req = req.basic_auth(&prov.client_id, Some(&prov.client_secret));
    } else {
        form.push(("client_id", prov.client_id.clone()));
        form.push(("client_secret", prov.client_secret.clone()));
    }
    let res = req.form(&form).send().await.map_err(|e| ApiError::Internal(e.into()))?;
    if !res.status().is_success() {
        let body = res.text().await.unwrap_or_default();
        return Err(ApiError::Internal(anyhow::anyhow!("token exchange: {body}")));
    }
    let token: TokenResponse = res.json().await.map_err(|e| ApiError::Internal(e.into()))?;
    let info: UserInfo = st
        .http
        .get(&d.userinfo_endpoint)
        .bearer_auth(&token.access_token)
        .send()
        .await
        .and_then(|r| r.error_for_status())
        .map_err(|e| ApiError::Internal(e.into()))?
        .json()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    let email = info.email.clone().unwrap_or_default().trim().to_lowercase();
    let verified = match &info.email_verified {
        Some(Value::Bool(b)) => *b,
        Some(Value::String(s)) => s == "true",
        // Microsoft's userinfo has no email_verified; its addresses are the
        // tenant's.
        _ => prov.kind == "microsoft",
    } && email.contains('@');
    let name = info.name.clone().or(info.preferred_username.clone()).unwrap_or_else(|| email.clone());
    let user = resolve_user(st, &prov, &info.sub, &email, verified, &name).await?;
    let session = auth::start_sso_session(&st.db, user, &format!("/auth/sso/{}", prov.provider_id)).await?;
    let next = url::form_urlencoded::parse(format!("n={next}").as_bytes()).find(|(k, _)| k == "n").map(|(_, v)| v.into_owned());
    let mut res = redirect(&safe_next(next));
    let secure = st.config.public_url.starts_with("https");
    res.headers_mut().append(SET_COOKIE, cookie(SESSION_COOKIE, &session, 30 * 24 * 3600, secure));
    res.headers_mut().append(SET_COOKIE, cookie(FLOW_COOKIE, "", 0, secure));
    Ok(res)
}

/// The account a provider's user signs in to: the one linked to them, or
/// the account with their (verified) email. A new account is made only for
/// someone with an invitation, or whose email domain the provider lets join
/// its workspace.
async fn resolve_user(st: &AppState, prov: &Provider, sub: &str, email: &str, verified: bool, name: &str) -> ApiResult<Uuid> {
    let db = &st.db;
    let subject = format!("sso:{}:{sub}", prov.provider_id);
    let mut user: Option<Uuid> = sqlx::query_scalar("SELECT user_id FROM users WHERE idp_subject = $1").bind(&subject).fetch_optional(db).await?;
    if user.is_none() && verified {
        user = sqlx::query_scalar(
            "SELECT user_id FROM users WHERE lower(email) = $1 AND idp_subject NOT LIKE 'invited:%' AND idp_subject NOT LIKE 'dev:%'
             ORDER BY created LIMIT 1",
        )
        .bind(email)
        .fetch_optional(db)
        .await?;
    }
    let domain = email.rsplit_once('@').map(|(_, d)| d.to_string()).unwrap_or_default();
    let domain_ok = verified && prov.domains().contains(&domain);
    let invited: bool = verified
        && sqlx::query_scalar(
            "SELECT EXISTS (SELECT 1 FROM invitations WHERE lower(email) = $1 AND accepted IS NULL AND revoked IS NULL
                AND created > now() - interval '14 days')",
        )
        .bind(email)
        .fetch_one(db)
        .await?;
    let user = match user {
        Some(u) => u,
        None if domain_ok || invited => {
            let id = Uuid::new_v4();
            sqlx::query("INSERT INTO users (user_id, idp_subject, email, name) VALUES ($1, $2, $3, $4)")
                .bind(id)
                .bind(&subject)
                .bind(email)
                .bind(name)
                .execute(db)
                .await?;
            crate::sharing::claim_placeholder_shares(db, id, email).await?;
            id
        }
        None if !verified => return Err(ApiError::Forbidden(format!("{} didn't confirm your email address", prov.name))),
        None => {
            return Err(ApiError::Forbidden(
                "No workspace here lets you in yet. Ask an admin to invite you.".into(),
            ))
        }
    };
    if invited {
        // Open invitations for this (verified) email are accepted, each with
        // its seat (one that has no seat left waits, open).
        let open: Vec<Uuid> = sqlx::query_scalar(
            "SELECT invitation_id FROM invitations WHERE lower(email) = $1 AND accepted IS NULL AND revoked IS NULL
               AND created > now() - interval '14 days'",
        )
        .bind(email)
        .fetch_all(db)
        .await?;
        for id in open {
            let mut tx = db.begin().await?;
            let row: Option<(Uuid, String)> = sqlx::query_as(
                "UPDATE invitations SET accepted = now() WHERE invitation_id = $1 AND accepted IS NULL AND revoked IS NULL RETURNING workspace_id, role",
            )
            .bind(id)
            .fetch_optional(&mut *tx)
            .await?;
            let Some((w, role)) = row else { continue };
            let already: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM members WHERE workspace_id = $1 AND user_id = $2)")
                .bind(w)
                .bind(user)
                .fetch_one(&mut *tx)
                .await?;
            if !already && crate::billing::seat_guard(st, &mut tx, w, user, Role::parse(&role)?).await.is_err() {
                let _ = tx.rollback().await;
                continue;
            }
            sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
                .bind(w)
                .bind(user)
                .bind(role)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, w, &[user]);
        }
    }
    if domain_ok && ws::role(db, prov.workspace_id, user).await?.is_none() {
        let mut tx = db.begin().await?;
        if crate::billing::seat_guard(st, &mut tx, prov.workspace_id, user, Role::Member).await.is_ok() {
            sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, 'member') ON CONFLICT DO NOTHING")
                .bind(prov.workspace_id)
                .bind(user)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, prov.workspace_id, &[user]);
        } else {
            let _ = tx.rollback().await;
        }
    }
    if ws::list_for_user(db, user).await?.is_empty() {
        return Err(ApiError::Forbidden("No workspace here lets you in yet. Ask an admin to invite you.".into()));
    }
    Ok(user)
}
