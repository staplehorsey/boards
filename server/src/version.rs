//! Which Boards this server is, and which clients it works with
//! (docs/DISTRIBUTION.md, "Version handshake"). `GET /app-config` answers
//! them as `version`, `protocol` and `min-client-protocol`.
//!
//! `PROTOCOL` numbers the wire format and API between client and server. It
//! changes only when they change incompatibly, on both sides at once (the
//! client's is `app.version/protocol` in src/cljs/app/version.cljs).

/// This server's protocol.
pub const PROTOCOL: u32 = 1;

/// The oldest client protocol this server still serves.
pub const MIN_CLIENT_PROTOCOL: u32 = 1;

/// The release: `BOARDS_VERSION` at build time (the root package.json's,
/// from scripts/dist-server.mjs), else the crate's version.
pub fn version() -> &'static str {
    match option_env!("BOARDS_VERSION") {
        Some(v) if !v.is_empty() => v,
        _ => env!("CARGO_PKG_VERSION"),
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn protocol_matches_the_client() {
        let client = include_str!("../../src/cljs/app/version.cljs");
        assert!(client.contains(&format!("(def protocol {})", super::PROTOCOL)), "app.version/protocol must equal PROTOCOL");
    }
}
