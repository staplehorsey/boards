//! Email, when `SMTP_URL` is set: invitations and password reset links.
//! Without it, the app shows those links for an admin to pass on.
//!
//! `SMTP_URL` is lettre's form: `smtps://user:pass@smtp.example.com` (TLS),
//! `smtp://user:pass@smtp.example.com:587?tls=required` (STARTTLS), or
//! `smtp://localhost:25` (plain, for a local relay).

use lettre::message::{header::ContentType, Mailbox};
use lettre::{AsyncSmtpTransport, AsyncTransport, Message, Tokio1Executor};

use crate::state::AppState;

pub fn enabled(st: &AppState) -> bool {
    st.config.smtp_url.is_some()
}

/// Sends a plain-text email. Errors are logged, not returned: email is a
/// convenience on top of links the app also shows.
pub async fn send(st: &AppState, to: &str, subject: &str, body: &str) -> bool {
    let Some(url) = st.config.smtp_url.as_deref() else { return false };
    let result: anyhow::Result<()> = async {
        let from: Mailbox = st.config.smtp_from.parse()?;
        let to: Mailbox = to.parse()?;
        let msg = Message::builder()
            .from(from)
            .to(to)
            .subject(subject)
            .header(ContentType::TEXT_PLAIN)
            .body(body.to_string())?;
        let transport = AsyncSmtpTransport::<Tokio1Executor>::from_url(url)?.build();
        transport.send(msg).await?;
        Ok(())
    }
    .await;
    match result {
        Ok(()) => true,
        Err(e) => {
            tracing::warn!(error = %e, "couldn't send email");
            false
        }
    }
}
