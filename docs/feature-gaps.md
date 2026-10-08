# Feature gaps: original app vs. the port

What a person could do in the original app that they can't do in the port yet. Written 2026-10-07 from the
recovered bundle (`dist/s/app/main.*.js`, annotated as `.cache/annotated/main.js`), `src/cljs` and `server/src`.
This is a gap report: nothing here is implemented.

## How this was made

1. **Namespaces.** 530 keyword namespaces of the original appear nowhere in the port. They were grouped into features
   by their names (`grep '^<ns>/' orig.txt`) and by the code around their keywords in the annotated bundle. Then the
   port was grepped (client and server) for each feature's labels, keywords and concepts.
2. **UI strings.** Every English UI-like string literal in the bundle (4,638) was checked against the port's source
   (`src/cljs`, `server/src`, including `server/src/pages/*.html`): 3,131 are absent. Most of those are library
   messages (elkjs, yaml, zip, exif and the like) or error text. The rest, about 600 labels, were read one by one
   and grouped with the namespaces. They are the "labels" quoted as evidence below.
3. **Commands, tooltips and shortcuts.** Every `:title` in a command-menu definition and every tooltip, label or
   description near a `:shortcut` were compared with the port. The command menu is almost complete: of 163 command
   titles, 151 exist in the port. The 12 missing ones are listed under the features they belong to.

Namespace classification (530 namespaces):

| Class | Namespaces | Feature groups |
|---|---|---|
| PORTED (same feature, other names) | 231 | most board, editor, table, comment, search, folder internals |
| PARTIAL | 106 | 18 |
| MISSING | 81 | 25 |
| OUT OF SCOPE | 112 | 8 |

The feature lists below are finer-grained than the namespace groups. They also include gaps found only through UI
strings, such as the public embed dialog, resending invitations and the preferences page.

Note: `docs/COVERAGE.md` and `docs/PORT-TODO.md` are stale. COVERAGE lists comments, tables, tasks, voting, the
time machine and presentation as "not started" or "out of scope", and PORT-TODO counts 81 TODOs. The source now
has 10 `TODO(port)` comments, and most board features are ported.

Size: **S** up to a few days, **M** about one to two weeks, **L** more than that.

---

## Ported under other names (not gaps)

These namespaces are missing, but the feature is there:

| Original | Port |
|---|---|
| `board.history.state.{fwd,rev,session}`, `common.time-machine.state` (time machine) | `board.history.*`, `page.history.state`, server `item_log` |
| `board.comment.cluster.state`, `.spatial`, `.views.sidebar` (comment clustering, panel) | `board/comment/cluster.cljs`, `board/comment/sidebar.cljs` |
| `common.comment.*` (threads, discussion, editor, index) | `board.comment.*`, `common.comment.state.*`, `editor.blockument.comment.state`, `page.comments.views` |
| `search.state.{global,unified-menu,everything}` | `search.state.combined-menu`, `search.views` (client-side over synced items, with "Search in this board/doc") |
| `folder.state.tabbed-layout.dnd`, `multipage.*` | `folder.state.tabbed-layout`, `multipage.state`, `multipage.views` (tab drag reordering) |
| `items.access-request.*`, `items.password.*` | `items.share.*`, `items.views.content`; server `requests.rs`, `sharing.rs` |
| `workspace.state.domains`, `.create.*`, `.leave`, `.members.role.change-modal` | `workspace.settings.*`, `workspace.state.role-request`; server `domains.rs`, `workspaces.rs` |
| `board.clipboard.images`, `board.clipboard.excalidraw.normalize` | `board/clipboard/paste.cljs`, `board/clipboard/excalidraw.cljs` |
| `board.share.state.download.status` (frames as a zip) | `board/share/zip.cljs`, `board/share/views/download.cljs` |
| `board.plan.stack.sidebar.state` (stack panel) | `board/plan/stack/panel_state.cljs` |
| `board.mindmap.ai.state` (AI ideas) | `board/ai`, server `ai.rs` |
| `board.multiplayer.selection.state`, `.state.viewport` (others' marquees, following) | `board.multiplayer.state`, `board.multiplayer.views` (follow-controller), `file.titlebar.viewers` |
| `flowchart.graph`, `sequence-diagram.diagram`, `board.mermaid.state` | `board.mermaid.*` (Mermaid import/export, Copy as Mermaid) |
| `board.freehand.state.smart` (shape detection) | `board.freehand.state` (Detect shapes) |
| `common.table.{cell,col,row,head,…}.state` (board tables) | `board.table.*`, `common.table.*` |
| `editor.nest.*`, `editor.blockument.nest.state` (boards and folders nested in docs) | `editor.nest.views` |
| `editor.{toggle,quote,soft-return,markdown-shortcuts,list-blocks,emoji}.*`, `editor.code-block.syntax.*` | `editor.toggle.state`, `editor.quote.state`, `editor.core.views.input`, `editor.emoji.model`, `board/text/syntax.cljs` (Shiki) |
| `app.smartypants`, `app.spellcheck` | `editor.smart-delimiters` (curly quotes), `editor.spelling.*` |
| `account.auth.*` (sign up, log in) | server `accounts.rs`, `oidc.rs`, `pages/auth.html` |
| `notifications.state.{fetch,delete,read}` (inbox) | `notifications.state`, server `notifications.rs` |
| `library.theme.state`, `library.template.state` | `theme.editor.*`, `template.state` (Save as template) |
| `editor.core.*`, `editor.composition.*`, `editor.placeholder.*`, `page.plugin.scroll-restoration`, … | the port's DOM editor (`editor.core.views.input`, `board.editor.views`, `page.views`) |

---

## Boards

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Paste from FigJam, Miro and Lucidchart | PARTIAL (Excalidraw done) | Copy shapes in those apps and paste them as native board objects | `board.clipboard.figjam.normalize`, `common.clipboard.miro`; "Lucid import rejected", "Clipboard import rejected"; `board/clipboard/state.cljs:14` TODO | M | none |
| Image and file attachment actions | DONE on boards (docs: lane H) | Done: the bar of a picture (download, add text as a caption, frame, scale to 100%, crop, rotate, flip horizontal, replace), of a video (download, text, frame, scale, replace) and of a file (preview a PDF in the viewer, download, rename, replace). Not on boards in the original either: a lightbox (it is for docs and comments only). Missing: the "Sorry, this image is missing" notice over a picture whose file will not load | `common.attachment.views.pdf` (`pdf-viewer-modal`), `board.image.state` (`toggle-frame`, `reset-scale`); `board/attachment/editing.cljs`, `board/attachment/model.cljs` | S | none |
| Copy link options | DONE | The Share dialog's "Link to this board": "Include board position" (the view after an @) and "Open in presentation mode" (the :p option; a link with it opens presenting); each turns the other off | `board.share.views.link` (`include-pos?`, `presentation?`); `items.share.views/board-link`, `items.url.opts` (`encode`, `decode`), `tests/server/share-link-options.mjs` | S | none |
| Hover preview of linked items | DONE (boards and docs, in docs and on the canvas, after 400 ms; folders have none, as in the original, whose previewable? needs a file thumbnail) | Hovering a board, doc or folder mention on the canvas (or in a doc) shows a preview card | `board.editor.element.ref.preview.canvas/item-hover-preview`, `editor.ref.preview.state`; `:ref-icon` TODO at `board/canvas/draw.cljs:276` | M | none (thumbnails exist) |

The board editor itself is close to complete. Its namespaces in the missing list are internals of ported tools:
connectors, compound drag, wireframe parts, voting, the debug overlays and the like.

## Docs and the editor

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Tables in docs | MISSING | Insert a table block in a doc (from "/" Table) and edit it like a board table | `page.table.{state,model,plugin,context.views,comment.state}` (7 ns); TODO at `editor/slash/state.cljs:17` | L | none (rows are items) |
| Embeds in docs | MISSING | "Add embed": paste a URL or embed code, or search the workspace, to embed a video, page or item in a doc; a mention's "Embed" display option | `editor.embed.{state,model,input-mode.state,block-menu.state}`; "Add embed", "Enter URL, embed code, or search…"; TODOs in `editor/ref/plugins/display_as_menu/state.cljs`, `board/editor/state.cljs:153` | M | none (`link.enrich` exists); maybe oEmbed lookups |
| Block handle menu and drag to reorder | MISSING | The handle left of a hovered block opens a block menu (turn into, duplicate, delete, copy link) and drags blocks, including several at once, to reorder them | `editor.reorder.state` (`drag-start`, `multi-block-drag-id`, `show-drag-handles?`), `editor.block-button.state`, `page.block-button.*`; the port's handle is drawn with `pointer-events: none` (`board/editor/views.cljs:717`) | M | none |
| Images and files in docs | PARTIAL (insert and show) | Resize an image, choose Full width or Fit to text, add, show or hide a caption, crop it, expand it in a lightbox, rename a file, drag files into the doc, reupload a failed image | `editor.image.state` (`resize`, `toggle-caption-visibility`, `reupload-image`), `editor.image.crop.state`, `editor.attachment.state(.rename)`, `editor.attachment.drag.*`, `app.lightbox.state`; "Add caption", "Full Width", "Fit to text", "Crop image" | M | none |
| Others' carets in docs | MISSING | See where other people are typing and what they have selected in a doc | `editor.multiplayer.{state,plugin}` (`cursors`, `user-selection`, `notify-cursor`) | M | presence messages for text selections (the socket already carries board presence) |
| Backlinks | MISSING | "Show backlinks": a panel at the end of a board or doc listing the items that link to it | `common.backlinks.state` (`refresh-backlinks`, `results`); "Show backlinks", "Hide backlinks"; `file/titlebar/views.cljs:157` notes it needs the server's link index | M | a link index (refs in item data) with a `items.backlinks` query; or the client scans synced items |
| Callout blocks | PARTIAL (one fixed blue style) | Callout colors and icon presets (Info, Tip, Warning, Red Flag), the icon picker with recent icons, nested callout levels | `editor.callout.state` (`set-callout`, `update-callout`, `shift-callout-level`, `existing-callout-styles`), `editor.callout.plugin` (`existing-callout-presets`); "Red Flag", "Recently selected", "In this doc" | S | none |
| How links show in docs | PARTIAL (inserting links is done) | Show an external link as its URL, its page title or a card | `editor.link.plugin.display-as-menu.*`; "View as URL", "View as title", "View as card" | S–M | none (`link.enrich`, `link.snapshot` exist) |
| Find in doc | PARTIAL | Matches are highlighted in the doc, including inside collapsed toggles and nested items, while you step through them | `page.search.{state,plugin}` (`text-ranges`, `local-expansion-choices`); the port's "Search in this doc" goes through the global search popup | S | none |
| Markdown import | DONE (drop .md/.markdown on a folder page; front matter as callouts; 1 MB limit; progress bar) | Drop `.md` files into a folder (or import them) to make docs | `page.state.import-markdown` (`import-markdown-files`); `folder/views/content.cljs:37` notes it isn't ported | S–M | none on the client path; optional `workspace.import` support |
| Deleted pages | DONE ("Show deleted pages/files/nested files" in the menu with the count, the command Show/Hide deleted files, the panel with Restore and Permanently delete) | "Show deleted files/pages" inside a tabbed folder or doc, with Restore and Permanently delete | `items.removed.{state,views}`; "Deleted pages", "Show deleted nested files", "Permanently delete" | S | none (trash ops exist) |
| Toggle list shortcuts | PARTIAL | alt-, shift- and alt-shift-click on a toggle to collapse or expand all, siblings or a whole level | "Collapse all", "Expand siblings", "Collapse level" | S | none |
| Spelling dictionary | PARTIAL | "Your dictionary": words spellcheck should ignore; searching the language list | `editor.spelling.settings.state` (`search-text`); "Your dictionary", "Separate words with space or comma.", "Search languages…" | S | none (kept in user data) |
| Mention hint | PARTIAL (mentions done) | A one-time popup on a person chip in a doc: "Mentioned people are not notified" | `editor.ref.plugins.people-chip.*` | S | none |
| Screen-reader support | MISSING | Better screen-reader semantics for docs (behind a flag in the original) | `editor.a11y.plugin`; flag "Enables improved screen reader support for Docs." | M | none |

## Tables

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Comments on table cells | MISSING | Comment on a single cell; badges show on cells, with unread counts | `common.table.comment.{state,views}` (13 names: `cell-comments`, `total-unread-count`), `page.table.comment.state`; the table bar passes `:comment? false` (`board/table/contextbar.cljs`) | M | none (comment items with a cell anchor) |
| Others' cell selections | MISSING | See which cells other people have selected | `common.table.multiplayer.state` | S | a presence field |
| Sort descending | PARTIAL | The column menu has only "Sort ascending" | "Sort descending" | S | none |
| Tables in docs | MISSING | see Docs | | | |

## Tasks

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Task fields | DONE, built from the original's code and not compared against the reference (the offline reference never gets the server config that turns the fields on). The server writes the default config (Status with six options, Lead, Member: `server/src/task_config.rs`) into the task containers it makes; boards without one get it in server mode; offline the page shows no fields, as the reference does. Still missing: single- and multi-select fields other than Status, field counts on the card | Status (Early ideas → Active → Done/Cancelled, with colors and icons), person fields (Lead, Member), "Edit options" / "Add option…" | `task.state` (`set-field`, `upsert-select-option`, `field-counts`, `task-config`); the default config at main.js:505646 | done | the task CSV export names the status |
| Task references | DONE, built from the original's code and not compared against the reference. A task link pasted into a doc embeds the task as a card ("Embedded task from <board>", its title and status); pasted on another board it is a card of the same task there (it says "Embedded task from <board>" over it, and follows the task's edits); the task's page lists where it is shown ("Referenced in"). The references are read off the loaded items (`task.state.index`), not kept in an index as the original does | Embed a task in a doc or another board ("Embedded task from …") and list where a task is referenced | `task.state.index` (`item-ids-referencing-task-id`), `task.editor-plugin`, `board.plan.task.state.ref`; "Embedded task" | done | none |
| Task modal text options | DONE, built from the original's code and not compared against the reference. The full-screen task page follows the font scale and text width (Ctrl +, Ctrl -); `task.state.text-options.modal` is built and unit-tested, but the port has no task modal to use it | Font scale and text width of the full-screen task view | `task.state.text-options.{full-screen,modal}` | S | none |

## Comments and notifications

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Email notifications | MISSING | Get mentions, replies, assignments, access requests and invitations by email, and a daily digest | `notifications.preference` (`daily-digest`, `mention`, `assigned`, `reaction`, …); "Daily digest", "Messages are sent to the email associated with the workspace." | M | **yes**: mail on each notification (honoring preferences), a digest job, unsubscribe links. Today `mail::send` is used only for invitations, password resets and access or role requests |
| Notification preferences | MISSING | Choose per type (comments, mentions, assignments, reactions, file invites, access and role requests, new domain members) and per channel (inbox, email, push) | `notifications.preference`, `settings.prefs.notifs.views.state` (`toggle-notification-channel`, `toggle-notification-type`) | S–M | store preferences per user; filter on send |
| More inbox kinds | PARTIAL (mention, reply, comment, assignment) | Inbox entries for reactions, file invitations, access and role requests, new domain members | `notifications.preference` types; `notifications.rs` creates only `mention`, `reply`, `comment` and `assignment` | S | new notification reasons |

## Sharing and access

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Public (anonymous) access | DONE (public access on the item's own address, `item_public`; tests/server/public-links.mjs) | "Enable public access: Anyone will be able to see the content" without an account; anonymous viewers show in the viewer list; "Allow anonymous comments" | `app.state.visitor` (`get-visitor-token`), `items.state.multiplayer/anonymous-visitor-ids`; "Enable public access", "Anonymous viewer", "Allow anonymous comments". The port's link shares need a login (`oidc::share_link` redirects to `/auth/login`) | L | **yes**: visitor tokens, a read-only (or comment-only) sync and socket scoped to one shared item, rate limits |
| Embed a board on another site | MISSING | The "Embed…" dialog: an iframe snippet, "Embed as presentation", "Crop to current viewport" | `board.views.embed`, `board.embed.state`; "Embed…", "Embed as presentation", "Crop to current viewport" | M | an embed route and frame headers (needs public access) |
| Leave a shared item | MISSING | A guest removes a board or folder someone shared with them from their sidebar | `items.state.pinlist.leave` (`leave-item`, `can-leave-item?`) | S | delete one's own share row |
| Permission summary | PARTIAL | The share dialog says who can access the item ("Current permissions: anyone in workspace can access") | strings at main.js:350030-350042 | S | none |
| Workspace sharing policy | MISSING | "Prevent files from being shared outside of the workspace"; turn password-protected links on or off for the workspace | `settings.uploads.state` strings; flags "Allow password-protection of shared files" | S | enforce on `items.share` |

## Workspaces, teams and accounts

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Account settings page | PARTIAL (server only) | Change your name and photo, change or create a password, turn 2FA on or off, view recovery codes, delete your account | `settings.account.views` (`delete-account`, `create-password`), `settings.account.photo.state`, `account.state.mfa`, `account.mfa.model` (`mfa-recovery-code`); "Delete account", "Danger zone", "Boards 2FA recovery codes". The server has `account.update-profile`, `account.change-password` and `account.*-totp`, but no client code calls them. 2FA can be enrolled only from the auth page when a workspace requires it | M | recovery codes, avatar upload, account deletion |
| Re-authentication | MISSING | Ask for the password or code again before sensitive changes | `account.state.reauth` (`require-reauth`, `mfa-recovery?`) | S | a fresh-auth check on sensitive actions |
| Several emails per account | MISSING | Add, verify, remove and make primary several emails; pick which one each workspace uses for notifications | `account.state.email`, `account.email.verification.state`, `settings.account.email.views`, `workspace.state.{email,select-email}`, `settings.account.workspaces.*` | M | `user_emails` table, verification mails |
| Find and join workspaces | PARTIAL (server only) | "Joinable workspaces": workspaces your email domain may join, with member photos; the no-workspace screen offering them | `account.state.joinable-workspaces`, `workspace.state.no-workspace`, `settings.workspace.domains.callouts.*`; the server has `workspace.list-domain-joinable` and `workspace.join-by-domain`, but no client code calls them | S | none |
| Teams | PARTIAL (create, private teams, members, join) | Leave a team, set a board or doc as the team's home tab, default member role, team editors, an "All teams" directory with search, the everyone team, team settings (rename, convert open↔private) from the team page | `team.state.home` (`set-team-home`), `team.state.members`, `team.state.everyone`, `team.views.all-teams`; "Leave team", "Set as team home", "Default member role", "All teams (", "Search teams", "Convert to private team" | M | `team.leave`, a team home column, a default role |
| Guest management | MISSING | Admins list guests and what is shared with them, promote a guest to member, editor or viewer, remove a guest, download the list as CSV | `workspace.state.guests` (`promote-guest`, `load-shared-items`); "Promote to workspace member", "Download as CSV" | S–M | list guests and their shares; promote |
| Resend or clean up invitations | MISSING | "Invite resent", "Remove expired invitation" | `settings.people.invite.state` | S | `workspace.resend-invitation` |
| User offboarding | MISSING | When someone leaves, move their private files to a chosen folder automatically (or "In 72 hours" / "Leave files alone") | `settings.security.offboarding.state`, `workspace.state.offboarding-dialog`; "User offboarding", "Move user files to". `workspace.remove-member` only deletes the member row, so that person's private section is orphaned | M | move the private section's items on removal; a setting for the target folder |
| Workspace avatar | MISSING | Upload a workspace logo | `settings.workspace.avatar.state` (`update-avatar`); EDITIONS.md promises "icon", but `workspace.update` takes only `name` | S | avatar upload and storage |
| Workspace URL key | MISSING | A short workspace key in URLs | `settings.workspace.key.state` | S | a slug column and routing (custom domains partly cover this) |
| Admin-only invites, uploads switch | MISSING | "Only admins can invite new members", "Allow file uploads", "Hide email invite form", "Prevent new workspace creation", "Prevent default color theme edits" | `workspace.state.update` (`toggle-admin-only-invites`, `toggle-attachments`), `workspace.state.domains` labels | S–M | workspace policy columns enforced in `workspace.invite`, `attachment.initiate-upload`, `workspace.create` |
| Uploads admin | MISSING | See the workspace's largest files and storage use | `settings.uploads.state` (`request-attachment-details`); "Largest files" | S | list assets by size |
| SCIM provisioning | MISSING | Provision and deprovision members from an IdP with SCIM | `settings.security.saml.state` (`get-scim-token`, `update-enable-scim`); "User provisioning (SCIM)" | L | a SCIM 2.0 endpoint |
| SSO session expiry | MISSING | A configurable SSO session timeout, and the "Session expiring soon / Renew session" notice | `app.state.actionbar` (`show-saml-session-expiry-notice`); "Your SSO session has expired", "Extend session" | S | session max-age by provider |
| SAML sign-in | PORTED | through Zitadel (Settings → Sign-in → SAML); "Require SAML" is turning off password sign-in | | | |

## Settings, billing and integrations

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Preferences page | MISSING | Invert zoom direction, interface mode, link handling (open in the desktop app), unread badge on the app icon | `settings.prefs.views`; "Invert zoom direction", "Select the mode of the interface", "Link handling", "App icon". The port reads `:invert-zoom` (`board/canvas/views/wheel.cljs:7`), but nothing sets it | S | none (user data) |
| Billing details in the app | PARTIAL (Stripe Checkout and the portal) | Compare plans, switch to annual, downgrade or cancel with a summary of billing changes, tax and VAT info, invoices in the app | `settings.plans.*`, `settings.billing.{info,taxonomy}.state`, `workspace.state.sub` (37 names) | M | only if moved out of the Stripe portal |
| Slack integration | MISSING | Connect Slack workspaces: link unfurls, notifications in Slack ("Shared in Slack"), per-user permissions, syncing custom emojis from Slack | `settings.integrations.slack.*`, `settings.integrations.detail.*`, `oauth.state.slack`, `settings.emojis.state/sync-from-all-slack-workspaces` | L | Slack app OAuth, events and unfurl endpoints, bot messages |
| OAuth for MCP and other clients | MISSING | An OAuth consent page ("View and create files across your workspaces"), so a client like Claude.ai's connectors can sign in without a pasted token; the list of connected apps with Remove | `oauth.state` (`mcp?`, `approve`, `granted-scopes`, `selected-workspace-id`), `settings.account.integrations.*`; the port's `/mcp` takes bearer API tokens only | M | **yes**: an OAuth 2.1 authorization server (metadata, dynamic client registration, PKCE, consent, token revocation) |
| Custom emojis | PORTED | Settings → General | | | |

## Search and navigation

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Scoped search | DONE ("Search in Private…", "Search in Team…", "Search in this folder…" on folder pages; searches the subtree) | "Search in Private…" or "Search in Team…" from a section | `search.state.context` (`here-search?`) | S | none |
| Backlinks | MISSING | see Docs | | | |

## AI

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Agent tools for diagrams and structure | PARTIAL (`flowchart_create`, `sequence_diagram_create` from Mermaid and `mindmap_create` from an outline done, server-side in `agent_mermaid.rs`; targeted edits of those, tables by row and column, the REPL, undo/redo, navigate and help search not ported) | The in-app agent and MCP make flowcharts and sequence diagrams from Mermaid, mind maps from an indented outline, edit them with targeted operations, edit tables by row and column, build wireframes in a Clojure REPL, undo or redo its own changes, navigate, search help docs | `ai.mcp.ai-tools.*` (11 ns), `mcp.icons.search`; tool descriptions at main.js:475667-485579 ("Create a flowchart from Mermaid syntax", "Create a mindmap from indented text format", "Edit table using targeted EDNL operations", "Undo the last action on a board"). The port's MCP has 26 generic tools (`add_objects`, `update_objects`, `update_doc`, …) | M | new MCP tools (the Mermaid parser exists client-side; it would need a server version) |
| Confirm destructive agent actions | DONE (saved chats: "Delete items?" with Deny, Always Allow, "Delete N items", 20 s timeout) | The agent asks "Delete items? This can be undone." instead of being denied delete tools | `ai.mcp.confirm`; `ai_chat.rs` withholds destructive tools | S | a confirmation round trip in `ai.chat` |
| Chat attachments | DONE (pick, paste or drop; scaled to 2048 px) | Attach or drop images into the agent chat | `ai.chat.attachments.*`; "Attach image", "Drop image to attach" | S–M | image content blocks in `ai.chat` |
| Chat sessions | PARTIAL (saved on the server, restored on any device, chat menu; no live streaming to other devices) | Chats saved on the server and restored on any device; other viewers see a streaming answer live | `ai.chat.state.session` (`ensure-chat-container`, `restore-chat`), `ai.chat.state.stream` (`remote-streams`) | M | chat storage and broadcast over the socket |
| Model choice | DONE (`AI_MODELS`, current model ids; picker in the panel) | Pick Haiku, Sonnet or Opus for the agent | "Haiku 4.5", "Sonnet 4.6", "Opus 4.7" | S | pass the model through |
| Agent entry points | DONE ("+ Ask agent" in a folder's create row, Ask agent... in the create-new modal, a tabbed folder's add-page menu and empty state; the chat puts new files in that folder) | "Ask agent to add page" in a tabbed folder's add-page menu, "Visualize ideas quickly with AI" | strings at main.js:503832, 354380 | S | none |

## Desktop

The port ships an Electron desktop edition (`desktop/`), so these are gaps for that edition. They matter less for a
server.

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Tabs | PORTED | desktop.tabs.state, desktop.tabs.history.state, desktop.tabs.views (src/cljs/desktop/tabs/): new, close, close others, reopen closed, duplicate, pin, drag to reorder, next and previous (menus, Ctrl+Tab, CmdOrCtrl+1…9), a pane and a back/forward history per tab, kept per workspace. A new tab shows My boards (the original's new-tab page isn't ported); the bar sits above the app instead of in a frameless title bar | | | |
| Native menus | PORTED | desktop/main.cjs, as desktop.menu.mac/windows: New Window (another window on the same library; local/windows.cljs keeps them the same), New Tab, Close Tab/Window, Paste and Match Style, Find in Page and Search, Zoom In/Out/100% (Larger/Smaller Text on a doc), Interface Scale (75–300%, kept), Toggle Sidebar, History (Back, Forward, Reopen), tab switching, Learn Boards, Keyboard Shortcuts, Troubleshooting → Reset App Data (offers to export first). Check for Updates shows only with an update feed set (BOARDS_UPDATE_URL), off by default; Account and Workspace Settings are server-only and not in the local app's menus | | | |
| Auto-update | MISSING | "Boards is ready to update", "Check for updates" | `app.version.state/new-desktop-version-available?` | M | a release feed |
| Open links in the app | PORTED | desktop.links.state and .views (src/cljs/desktop/links/): a server's page in the desktop app marks the account (user data :installed-desktop-app); in a browser, a board or inbox link from elsewhere asks "Open in desktop app?" (Open in app, Dismiss, Remember choice, kept in localStorage; "always" opens at once). Open in app goes to boards://open?url=…, the protocol the desktop app registers (electron-builder `protocols`; from source, setAsDefaultProtocolClient), which opens that page in a server window. The original found the app through a localhost server; this uses the protocol only | | | |

## Onboarding

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Tours | DONE for the invited-to-file tour (onboarding.tour; once per account, new accounts invited to a file). The inbox tour has no content in the reference (only its id, `notifications.tour.state/inbox`; no view is registered for it), so there is nothing to port | A tour for people invited to a board ("invited to file tour"), an inbox tour | `onboarding.tour.state`, `onboarding.tour.invite-to-file.*`, `notifications.tour.state` | S | none |
| Feature videos | NOT PORTABLE: dist/ has no video files (no .mp4/.webm/.mov/.gif anywhere) and the bundle's video catalogue is an empty map (`Qle`/`Kle` look ids up in `{}`), so the original build shows none either | Short how-to videos that pop up the first time a feature is used ("Watch video") | `onboarding.simple.state.video` (21 names) | S | none (needs hosted videos) |
| Template sidebar on new boards | MISSING | An empty new board opens a "Start with a template" sidebar | `board.sidebar.templates.state` (a no-op shim in the port) | S | depends on the template gallery |
| Team home intro | DONE ("Give your team a home" on a team page for its admins: a doc or board home, or "Hide the home tab"; the original's template service is absent, so the home starts empty) | "Give your team a home": "Start with a doc template" or "Start with a board template" | strings at main.js:365611-365638 | S | depends on team home |

## Templates

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| Template gallery | PARTIAL (your own saved templates: insert, use, save as) | Browse built-in and workspace templates by category (Brainstorming, Retrospective, Org charts, Product roadmaps, …), preview them, "Use without tips", "Browse similar", "Create new from template" for docs and boards, and a workspace template library shared with everyone | `template.browser.state` (41 names), `template.state.importer`, `template.state.actions`; categories at main.js:445687-445700; "Import From Template", "Use without tips", "Browse similar", "My templates" | M | ship a bundled template pack; list workspace templates (MCP `list_templates` already does this) |

## App shell

| Feature | Class | What it does for the user | Evidence | Size | Server work |
|---|---|---|---|---|---|
| New version prompt | MISSING | After the server is upgraded, open tabs see "New app version required" and reload instead of running stale code | `app.version.state` (`new-version-required?`, `show-new-version-popup?`); "Reload anyway" | S | a build id in `/app-config` or on the socket |
| Abuse reports | MISSING | "Report content": a viewer reports a shared item to the operator | `app.report.abuse.state`, `app.report.state`; "Report content", "I would like to report this because..." | S | store reports; list them in the Platform admin page |
| Image lightbox | MISSING | Click an image (in comments or docs) to see it full size | `app.lightbox.state`; noted at `app/pane/layout/views.cljs:55` | S | none |

---

## What a self-hosted user would miss most

In order:

1. **Email notifications and preferences.** Mentions, replies and assignments stay in the in-app inbox, so a team
   that isn't in the app all day misses them. (M, mostly server)
2. **Public links and embeds.** Every share needs an account, so a board can't go on a wiki, a website or to a
   client. (L, server)
3. **An account settings page.** Today you can't change your name, photo or password, or manage 2FA, from the app.
   The server actions mostly exist. (M, mostly client)
4. **Tables in docs.** "/" Table is the most visible missing doc block. (L, client)
5. **Moving blocks in docs.** The block handle doesn't drag or open a menu. (M, client)
6. **Embeds in docs**, and link previews shown as cards. (M, client)
7. **Image and file controls in docs and on boards**: resize, caption, full width, lightbox, PDF viewer, replace,
   download. (M, client)
8. **A template gallery** with bundled starter templates and a shared workspace library. (M)
9. **Backlinks.** (M)
10. **Offboarding and guest management**: what happens to a departing member's private files, plus listing and
    promoting guests. (M, server)
11. **OAuth for MCP clients**, so hosted agents such as Claude.ai connectors can connect without pasted tokens.
    (M, server)
12. **Task status and custom fields.** Without them, task cards don't work as a tracker. (L)
13. **Others' carets in docs.** (M)
14. **Teams completeness**: leave a team, team home, default role, team directory. (M)
15. **Workspace policy switches**: admin-only invites, uploads off, no sharing outside the workspace, plus the
    uploads overview. (S–M, server)
16. Smaller items, each S: the new-version reload prompt, join-by-domain discovery in the client, resending
    invitations, the preferences page (invert zoom), callout styles, find-in-doc highlighting, the spelling
    dictionary, leaving a shared item, table cell comments (M), Sort descending.
17. Larger and less central: Slack (L), SCIM (L), desktop tabs (L), FigJam, Miro and Lucid paste (M), AI agent
    diagram tools (M).

## What the reference's template service would provide

The browser and sidebar are built (`template.browser.*`, `board.sidebar.templates.*`). The vendor's own templates come from a
server folder (`standard-template-folder-id`) that is not shipped, so the port lists only the user's own templates. The
bundle holds the *vocabulary* of that library (main.js:445686-445698) but not the templates themselves: their names, boards
and thumbnails live on the server, so a bundled starter set would have to be written from scratch. The vocabulary:

- **Categories** (the browser's left list, `bej`): Popular, Diagrams, Product docs, Project management, Whiteboarding,
  Wireframes. Older ones kept as "[LEGACY]": Getting started, Design, Flowchart / diagram, Project management,
  Brainstorming, Strategy, Team ops, Research.
- **Uses** (`iNm`): Customer success, Data analytics, Design, Education / student, Engineering, IT, Leadership,
  Marketing, Operations, Product management, Sales.
- **Tags** (`jNm`, 27): Agile, Analysis, Just for fun, Launch plans, Mind maps, Notes, Org charts, Planning,
  Presentation, Prioritization, Process, Productivity, Product roadmaps, Project one-pagers, Remote teams, Retrospective,
  System architecture, Team building, Timeline, User flows, Wiki / knowledge base, Wireframe, Boards picks, Workshop and
  three hidden partner groups (Reforge, Webflow, Lenny Rachitsky).
- **Kinds**: Artifact, Example, Snippet, Tutorial.
- The sidebar's first group is a random sample of "Getting Started" templates (3, plus up to 8 more).

Decided: the port ships a starter set of its own (29 boards, our own layouts and words, as data in
`template.builtin.data.*`, with categories, tags, a description and a picture each), listed in the browser and the
sidebar in every edition; a server hides it with `BUILTIN_TEMPLATES=off`. The vendor's own templates are still missing.

## Out of scope

| Area | Namespaces | Reason |
|---|---|---|
| Internal admin, inspect and debug tooling | `inspect.*` (20), `debug.*`, `board.debug.*`, `board.perf*`, `page.debug.state`, `library.defaults.state`, `product-updates.spec`, `app.report.bug.inspect.state`, `*.state.debug` (43 in all) | The vendor's staff tools: workspace inspector, release-notes authoring, performance tests, debug sidebars. The port's Platform admin page covers what an operator needs. The board debug sidebar is in, for platform admins and developers (the `:debug` feature, or `{:debug? true}` in the local config `UNICONF`; Ctrl+Shift+F12): the Objects (with the health check), Settings, Move (fake movements) and Multiplayer (fake pointers) tabs and the Viewport section with its snapping switches. Its other tabs (App DB, Features, Item, Keybinds, Undo, …) are not. |
| Telemetry and surveys | `account.userevent.*`, `file.state.userevent`, `task.state.tracking`, `account.survey.state` | Product analytics and the signup survey |
| Design tokens and style data | `*.tokens`, `common.backlinks.colors`, `workspace.views.role`, `board.toolbar.mode.views`, `app.views.style`, `theme.fonts`, `fancy.*` | Data, not features. The port uses the original stylesheet. |
| Vendored libraries and schemas | `reitit.*`, `edamame.*`, `tools.reader`, `tailrecursion.*`, `uni.core.*`, `red.*`, `mp.m`, `lazy.router`, `*.spec`, `app.malli.schema` | Libraries and validation schemas, not user features |
| Hosted-service operations | `app.maintenance.*`, `app.releases.state`, `app.announce.state`, `account.state.support`, `app.report.bug.state`, `app.promote-jobs.state`, `workspace.state.consolidation` | Vendor maintenance banners, release-note popups, the support desk and bug-report upload, a jobs link, account-consolidation marketing |
| AI credits and cancellation survey | `account.state.credits`, `settings.credits.*`, `ai.state.credits`, `settings.plans.cancellation-survey.state` | Reselling metered AI. A self-hosted server uses its own `ANTHROPIC_API_KEY`. |
| Signup sandbox funnel | `file.state.sandbox.*`, `template.state.promo` | Try-before-signup boards imported after registration (hosted marketing) |
| Google Workspace and Notion add-ons | `oauth.state.google`, `oauth.views.google`, the Notion part of `settings.account.integrations` | Marketplace apps tied to the vendor's hosted service |
