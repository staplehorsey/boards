# 2026-10-11: sort keys stored as keywords

A one-off repair of a server database, run by hand. Nothing in the app or the server builds,
imports or runs it.

## What went wrong

The server's sort keys step characters up by code, as the original's do, so past a few hundred
(a long paragraph's nodes, many blocks) a key starts with `:` (after `9`). Until 06b5cad the
server's transit writer took any string starting with `:` for a keyword, so a long doc made
through MCP stored `"~:4/srv1/"` where it meant the string `":4/srv1/"`. The app then could not
open the workspace: "Cannot compare :4/srv1/ to 6k/srv1/".

06b5cad fixed the writer (`transit::is_keyword`: a string ending with `/`, as every sort key
does, stays a string). Items written before it keep the bad key until repaired.

## When to run it

Once, on a database a server older than 06b5cad wrote to, if anyone made docs through MCP (or
the server's own doc writes) there. Running it again does nothing.

## How

Needs `psql` and `cargo`. Stop the server first (the repair moves workspaces' stags on).

```sh
# What would change (CSV of item, workspace, repaired data), without writing:
DRY_RUN=1 DATABASE_URL=postgres://… scripts/oneoff/2026-10-11-keyword-sort-keys/run.sh

# Repair:
DATABASE_URL=postgres://… scripts/oneoff/2026-10-11-keyword-sort-keys/run.sh
```

1. `select.sql` lists the items whose data may hold such a key.
2. The small Rust program (`src/main.rs`, which reads and writes transit with the server's own
   `server/src/transit.rs`) rewrites the ones that do.
3. `apply.sql` writes them in one transaction, each at its workspace's next stag, so open clients
   and the server's caches take them again.

`cargo test --manifest-path scripts/oneoff/2026-10-11-keyword-sort-keys/Cargo.toml` checks the
rewrite.

## A database that applied migration 0130

For a few hours the server did this repair itself at start, and its migration
`0130_repairs.sql` made a `repairs` table. Both are gone, so a server started on a database that
applied 0130 stops with "migration 130 was previously applied but is missing in the resolved
migrations". Such a database has been repaired already; forget the migration:

```sh
psql postgres://… -v ON_ERROR_STOP=1 -f scripts/oneoff/2026-10-11-keyword-sort-keys/forget-0130.sql
```

In development, these had applied it on 2026-10-11: `boards` (the dev database), `lane_u12`,
`lane_u13`.
