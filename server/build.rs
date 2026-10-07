// sqlx::migrate! embeds ./migrations; rebuild when a migration is added.
// BOARDS_VERSION (set by scripts/dist-server.mjs) is the release this server
// reports (version.rs); rebuild when it changes.
fn main() {
    println!("cargo:rerun-if-changed=migrations");
    println!("cargo:rerun-if-env-changed=BOARDS_VERSION");
}
