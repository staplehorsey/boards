//! Custom domains. A workspace can serve the app on its own domain (kind
//! `host`, e.g. boards.acme.com) and let people with matching email addresses
//! join it (kind `join`, e.g. acme.com).
//!
//! Ownership is proved with a DNS TXT record
//! `_boards-verify.<domain>` = `boards-verify=<token>`. Caddy issues
//! certificates on demand only for verified host domains: it asks
//! `GET /internal/tls-allowed?domain=…` first.

use axum::extract::{Query, State};
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::{new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

#[derive(Debug, Serialize, sqlx::FromRow)]
#[serde(rename_all = "kebab-case")]
pub struct Domain {
    pub domain: String,
    pub kind: String,
    pub verify_token: String,
    pub verified: Option<chrono::DateTime<chrono::Utc>>,
}

fn normalize(domain: &str) -> ApiResult<String> {
    let d = domain.trim().trim_end_matches('.').to_ascii_lowercase();
    let ok = !d.is_empty()
        && d.len() <= 253
        && d.contains('.')
        && d.split('.').all(|l| !l.is_empty() && l.len() <= 63 && l.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') && !l.starts_with('-') && !l.ends_with('-'));
    if ok {
        Ok(d)
    } else {
        Err(ApiError::BadRequest(format!("{domain} isn't a valid domain")))
    }
}

/// Looks up `_boards-verify.<domain>` TXT records over DNS-over-HTTPS.
async fn txt_records(st: &AppState, domain: &str) -> ApiResult<Vec<String>> {
    let res: Value = st
        .http
        .get("https://cloudflare-dns.com/dns-query")
        .query(&[("name", format!("_boards-verify.{domain}")), ("type", "TXT".into())])
        .header("accept", "application/dns-json")
        .send()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?
        .json()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    Ok(res["Answer"]
        .as_array()
        .map(|a| a.iter().filter_map(|r| r["data"].as_str()).map(|s| s.trim_matches('"').to_string()).collect())
        .unwrap_or_default())
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    Ok(match action {
        "workspace.create-domain" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Admin).await?;
            let domain = normalize(&get::<String>(p, "domain")?)?;
            let kind = p.get("kind").and_then(|k| k.as_str()).unwrap_or("host");
            if kind != "host" && kind != "join" {
                return Err(ApiError::BadRequest("kind is host or join".into()));
            }
            // A self-hosted server is the workspace's own domain already (config::Mode).
            if kind == "host" && !st.config.platform() {
                return Err(ApiError::BadRequest("custom domains are part of MODE=platform".into()));
            }
            let token = new_secret()[..24].to_string();
            let inserted = sqlx::query(
                "INSERT INTO domains (domain, workspace_id, kind, verify_token) VALUES ($1, $2, $3, $4) ON CONFLICT DO NOTHING",
            )
            .bind(&domain)
            .bind(w)
            .bind(kind)
            .bind(&token)
            .execute(db)
            .await?
            .rows_affected();
            if inserted == 0 {
                return Err(ApiError::BadRequest(format!("{domain} is already in use")));
            }
            json!({ "domain": domain, "kind": kind,
                    "txt-name": format!("_boards-verify.{domain}"), "txt-value": format!("boards-verify={token}"),
                    "cname": url::Url::parse(&st.config.public_url).ok().and_then(|u| u.host_str().map(String::from)) })
        }
        "workspace.get-domain-info" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let rows: Vec<Domain> = sqlx::query_as(
                "SELECT domain, kind, verify_token, verified FROM domains WHERE workspace_id = $1 ORDER BY created",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows)
        }
        "workspace.verify-domain" | "workspace.update-domain" => {
            let domain = normalize(&get::<String>(p, "domain")?)?;
            let (w, token): (Uuid, String) =
                sqlx::query_as("SELECT workspace_id, verify_token FROM domains WHERE domain = $1")
                    .bind(&domain)
                    .fetch_optional(db)
                    .await?
                    .ok_or_else(|| ApiError::NotFound("domain".into()))?;
            ws::require(db, w, user, Role::Admin).await?;
            // Tests (DEV_AUTH=1) use the reserved .test domains, which have no DNS: they verify as they are.
            let found = (st.config.dev_auth && domain.ends_with(".test"))
                || txt_records(st, &domain).await?.iter().any(|r| *r == format!("boards-verify={token}"));
            if found {
                sqlx::query("UPDATE domains SET verified = COALESCE(verified, now()) WHERE domain = $1").bind(&domain).execute(db).await?;
            }
            json!({ "domain": domain, "verified": found })
        }
        "workspace.delete-domain" => {
            let domain = normalize(&get::<String>(p, "domain")?)?;
            let w: Uuid = sqlx::query_scalar("SELECT workspace_id FROM domains WHERE domain = $1")
                .bind(&domain)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("domain".into()))?;
            ws::require(db, w, user, Role::Admin).await?;
            sqlx::query("DELETE FROM domains WHERE domain = $1").bind(&domain).execute(db).await?;
            json!({})
        }
        "workspace.list-domain-joinable" => {
            // Workspaces the caller may join through a verified email domain.
            // The domains of the account's default and verified emails.
            let at = crate::user_emails::domains(db, user.user_id).await?;
            let rows: Vec<(Uuid, String, i64)> = sqlx::query_as(
                "SELECT w.workspace_id, w.name, (SELECT count(*) FROM members m WHERE m.workspace_id = w.workspace_id)
                 FROM domains d JOIN workspaces w USING (workspace_id)
                 WHERE d.domain = ANY($1) AND d.kind = 'join' AND d.verified IS NOT NULL AND w.deleted IS NULL AND w.suspended IS NULL
                   AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = w.workspace_id AND m.user_id = $2)
                 ORDER BY w.name",
            )
            .bind(at)
            .bind(user.user_id)
            .fetch_all(db)
            .await?;
            // The original's account.state.joinable-workspaces reads workspace-name and member-count.
            json!(rows
                .into_iter()
                .map(|(id, name, count)| json!({"workspace-id": id, "name": name, "workspace-name": name, "member-count": count}))
                .collect::<Vec<_>>())
        }
        "workspace.list-joinable-member-photos" => {
            // A few members of a workspace the caller may join, to show who is there.
            let w: Uuid = get(p, "workspace-id")?;
            // The domains of the account's default and verified emails.
            let at = crate::user_emails::domains(db, user.user_id).await?;
            let ok: bool = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM domains WHERE workspace_id = $1 AND domain = ANY($2) AND kind = 'join' AND verified IS NOT NULL)",
            )
            .bind(w)
            .bind(at)
            .fetch_one(db)
            .await?;
            if !ok {
                return Err(ApiError::Forbidden("your email domain can't join this workspace".into()));
            }
            let rows: Vec<(Uuid, String, Option<String>)> = sqlx::query_as(
                "SELECT u.user_id, u.name, u.avatar_url FROM members m JOIN users u USING (user_id)
                 WHERE m.workspace_id = $1 ORDER BY m.last_active DESC NULLS LAST LIMIT 5",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, name, photo)| json!({"user-id": id, "name": name, "photo-url": photo})).collect::<Vec<_>>())
        }
        "workspace.join-by-domain" => {
            let w: Uuid = get(p, "workspace-id")?;
            // The domains of the account's default and verified emails.
            let at = crate::user_emails::domains(db, user.user_id).await?;
            let ok: bool = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM domains WHERE workspace_id = $1 AND domain = ANY($2) AND kind = 'join' AND verified IS NOT NULL)",
            )
            .bind(w)
            .bind(at)
            .fetch_one(db)
            .await?;
            if !ok {
                return Err(ApiError::Forbidden("your email domain can't join this workspace".into()));
            }
            let suspended: bool = sqlx::query_scalar("SELECT suspended IS NOT NULL OR deleted IS NOT NULL FROM workspaces WHERE workspace_id = $1")
                .bind(w)
                .fetch_one(db)
                .await?;
            if suspended {
                return Err(crate::workspaces::suspended());
            }
            let mut tx = db.begin().await?;
            crate::billing::seat_guard(st, &mut tx, w, user.user_id, Role::Member).await?;
            let joined = sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, 'member') ON CONFLICT DO NOTHING")
                .bind(w)
                .bind(user.user_id)
                .execute(&mut *tx)
                .await?
                .rows_affected()
                > 0;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, w, &[user.user_id]);
            if joined {
                crate::notify_mail::new_domain_member(st, w, user.user_id).await;
            }
            json!({ "workspace-id": w })
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

#[derive(Deserialize)]
pub struct TlsQuery {
    domain: String,
}

/// `GET /internal/tls-allowed?domain=…`: Caddy's on-demand TLS check. The
/// app's own host is always allowed; others only when verified.
pub async fn tls_allowed(State(st): State<AppState>, Query(q): Query<TlsQuery>) -> StatusCode {
    let Ok(domain) = normalize(&q.domain) else { return StatusCode::NOT_FOUND };
    let own = url::Url::parse(&st.config.public_url).ok().and_then(|u| u.host_str().map(str::to_string));
    if own.as_deref() == Some(domain.as_str()) {
        return StatusCode::OK;
    }
    let ok: Result<bool, _> = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM domains WHERE domain = $1 AND kind = 'host' AND verified IS NOT NULL)",
    )
    .bind(&domain)
    .fetch_one(&st.db)
    .await;
    if ok.unwrap_or(false) {
        StatusCode::OK
    } else {
        StatusCode::NOT_FOUND
    }
}

/// The workspace a verified custom domain serves.
pub async fn workspace_for_host(st: &AppState, host: &str) -> Option<Uuid> {
    let host = host.split(':').next()?.to_ascii_lowercase();
    sqlx::query_scalar("SELECT workspace_id FROM domains WHERE domain = $1 AND kind = 'host' AND verified IS NOT NULL")
        .bind(host)
        .fetch_optional(&st.db)
        .await
        .ok()
        .flatten()
}

#[cfg(test)]
mod tests {
    use super::normalize;

    #[test]
    fn normalizes_domains() {
        assert_eq!(normalize(" Boards.Acme.com. ").unwrap(), "boards.acme.com");
        assert!(normalize("localhost").is_err());
        assert!(normalize("bad_domain.com").is_err());
        assert!(normalize("-x.com").is_err());
    }
}

/// `GET /app-config`: what the client needs before login: the workspace this
/// host serves (on a custom domain), whether billing and login are on.
pub async fn app_config(State(st): State<AppState>, headers: axum::http::HeaderMap) -> axum::Json<Value> {
    let host = headers.get(axum::http::header::HOST).and_then(|h| h.to_str().ok()).unwrap_or("");
    let workspace = workspace_for_host(&st, host).await;
    let org: Option<String> = match workspace {
        Some(w) => sqlx::query_scalar("SELECT idp_org_id FROM workspaces WHERE workspace_id = $1")
            .bind(w)
            .fetch_optional(&st.db)
            .await
            .ok()
            .flatten()
            .flatten(),
        None => None,
    };
    let login = match &org {
        Some(o) => format!("/auth/login?org={o}"),
        None => "/auth/login".to_string(),
    };
    let builtin = st.config.auth == crate::config::AuthMode::Builtin;
    axum::Json(json!({
        "workspace-id": workspace,
        "login-url": if builtin { None } else { Some(login) },
        "billing": st.config.billing,
        // "selfhost" or "platform" (config::Mode): the client leaves out what the platform's parts need.
        "mode": st.config.mode.as_str(),
        // How people sign in here: "builtin" (the app's own forms) or
        // "zitadel" (redirect to login-url).
        "auth": st.config.auth.as_str(),
        "setup-needed": crate::accounts::setup_needed(&st).await,
        "sign-in": crate::sso::methods(&st, workspace).await,
        "email": crate::mail::on(&st),
        // The version handshake (docs/DISTRIBUTION.md): which Boards this is
        // and the oldest client protocol it serves.
        "version": crate::version::version(),
        "protocol": crate::version::PROTOCOL,
        "min-client-protocol": crate::version::MIN_CLIENT_PROTOCOL,
        // A local edition can sign in here (/auth/connect).
        "connect": true,
    }))
}
