# Radio Mennica — R83 Plugin Hub review candidate

Historical R82 source baseline: build #86, commit a66d24a0cac71f325908983ade51d400a30d132b (23 December 2026). This branch is a review candidate, not an accepted Hub release. The original source and build are retained separately. Intended submission repository: menaakkpp-sys/mennica-radio-plugin; the User-Agent intentionally identifies that repository.

## Features and data flow

- Browser-based radio: notification setting is now opt-in by default; RuneLite displays playback/notifications and allows voluntary SKIP voting. It does not play audio or automate game actions.
- Pairing: explicit checkbox, separate browser confirmation, own nickname, random pairing secret; unchecking clears local pairing and queues revocation. No game login credentials. Pairing is not Jagex identity verification.
- Clan roster: The paired Polska clan Owner or Deputy Owner explicitly clicks **SYNC** in Clan > Settings. The primary Polska ClanSettings roster (including offline members) is read locally; only character names and rank titles are posted with the pairing token as a Bearer credential. The client checks the local player's Owner or Deputy Owner rank on click and again before upload, validates a single owner and unique names, caps the input at 500 members and waits for two identical snapshots, with at most 50 eligible game ticks. No presence, ordinary chat, periodic roster upload, or automatic retry. Another explicit SYNC can be requested after completion. Logout/token change/unpairing reset or cancel work. The client-side rank gate is not proof of game identity or a security boundary. The unchanged backend still allows any active non-revoked pairing to submit a valid roster; server-side authorization, visibility and consent for other members remain open review items.
- Boss Week: When radio notifications and website pairing are enabled, Boss Week reads supported local GAMEMESSAGE/SPAM kill-count messages for the logged-in character. It sends the pairing token, own character name, boss, cumulative KC and event time to the clan contest service. No combat automation, other players' KC or periodic KC polling. A bounded queue (32) and in-flight guard serialize submissions; the direct endpoint falls back to the existing session + KC endpoints on 404/405/501, with a ten-minute compatibility window. The website determines contest eligibility and credit; this is not proof of game authenticity.
- Party Finder: disabled by default; random per-instance session token, voluntary create/join/leave/cancel; own name on create/join, selected activity/capacity, and organizer world only on creation or during owned recruitment. The world is withheld for PvP, high-risk, bounty, PvP arena and seasonal worlds. Recruitment notices and UI actions are local; no automatic game chat, hopping or action. Shared realtime revision and lease reduce list polling; HTTP fallback remains.
- Achievements: disabled by default; paired user selects the exact clan, and only DROP, RAID_DROP, PET_DROP and COLLECTION_LOG system events are eligible. Includes achievements of other clan members, not just the local player. The service receives own/reporting name, achievement player name, selected sanitized message, parsed item/value/source/category, timestamp, event digest and pairing token. No general chat export. Website/Discord publication is possible.
- Screenshot sharing: separate opt-in and explicit click for each own achievement; matching pending share ID/token and unique in-memory frame; pending shares are invalidated on consent, player, clan, pairing or game-state changes; screenshots may contain visible chat and other screen information. No background screenshot feed.
- Announcement board: optional read-only calendar and active clan coffer. Shows after the native welcome screen is dismissed; manual opening via the separate Clan Settings > Events context-menu action. Native Events action preserved.
- Clan Chat filtering: local visibility control for selected names; no network export.

## Changes specifically for review

- Removed the developer-only synthetic drop/raid/pet/collection log/KC generator, its overlay, setting and input hooks. Genuine events and production feature handlers remain.
- Corrected roster consent warning and source comments to describe the actual manual SYNC action, not an automatic upload.
- Removed raw Boss Week server rejection body from debug logging; retained HTTP status.
- Updated network, architecture and privacy documentation to R82 and preserved the fixed origin, User-Agent, API compatibility, and fallback behavior.

### R83 Filepath and consent follow-up (31 December 2026)

- Removed the use of `ScreenshotTaken.getPath()` and direct Java file access. The plugin identifies the unique in-memory frame obtained through RuneLite's DrawManager and delegates the actual save to RuneLite ImageCapture; the event's screenshot is matched by object identity, with PNG encoding via MemoryCacheImageOutputStream. No file is opened by the plugin. No artificial Filepath wrapper is needed because the plugin does not own file I/O.
- Screenshot sharing binds to the player, selected clan and pairing token. Session/consent changes invalidate outstanding shares and cancel their tagged network calls. Capture attempts have a 10-second pre-upload timeout; a stale frame or screenshot event cannot match a new attempt. Each upload still requires an explicit user click. The regular achievement transport is separate from screenshot session cancellation.
- Radio notification opt-in defaults to off; saved explicit config values are not migrated or rewritten. Pairing remains independent. Boss Week previously depended on radio and pairing and retains that condition.
- Manual SYNC checks the local leader rank (Owner/Deputy Owner) and rechecks before serializing the roster; HTTP route, payload, pairing and read-only public roster behavior are unchanged. The backend still needs separate authorization. No additional polling/API calls.
- Comparison: [Screenshot Gallery PR #20316](https://github.com/runelite/plugin-hub/pull/20316) was merged after removal of `getPath()`; [Clan Sync Loot Tracker](https://github.com/arunciss/clan-sync-loot-tracker/blob/751635123fb202dba7e86a156602e9ea603ab2a8/src/main/java/com/arc1s/clansync/ClanSyncPlugin.java#L364-L408) uses Owner/Deputy Owner rank checks.

R83 verification pending: compile; existing and new rank unit tests; manual Share during normal play, simultaneous native screenshots, timeout/no frame, unsuccessful local save, logout, world hop, player/clan/token changes, consent withdrawal, duplicate click and retry; confirm default radio behavior on new and existing profiles, and Owner/Deputy Owner vs other rank SYNC. No regression tests have been run for this candidate and the current upstream PR still points at R82.

### Announcement board: welcome-screen interaction fix

RuneLite can report LOGGED_IN before the native Welcome Screen has been dismissed. The earlier board could therefore load behind that screen and consume the game's click-to-play input. The fix is limited to AnnouncementBoardManager (e248771b4542d6f54f6514f59742e14e3a13a4d0).

- `isWorldReady()` checks LOGGED_IN, presence of the local player, and visibility of the native `InterfaceID.WelcomeScreen.UNIVERSE` widget. No game widget is modified or clicked by the plugin.
- Automatic loads and the manual context-menu action are gated by world readiness; asynchronous load completion rechecks the current session epoch, configuration and game readiness.
- Render-time eligibility is checked again. The frame and header hit regions are assigned only after the parchment background draws successfully.
- Mouse, scrolling and Escape handling is gated by a client-tick-maintained volatile readiness flag. Closing the board or losing world readiness clears hit regions, drag offsets, capture and scrollbar state, while an explicit close-button gesture can consume its own remaining events.
- The existing daily flag is based on a successfully drawn content frame, not the mere start of an HTTP request. The native Events action remains available. World hops do not reset the login's auto-open policy.
- No changes to the website, backend, endpoint payloads, refresh intervals or other plugin features. No additional network calls are introduced by these checks.

### Verification and source provenance

- Tested source reference: `f5bd0842a72c1da396d9a5bca2f8d9d196c82fa6` on the review branch (25 December 2026).
- [GitHub Actions build and existing automated tests](https://github.com/panmalema05-boop/panmalema05-boop-mennica-radio-plugin/actions/runs/51808530743): passed, including JAR non-empty check and artifact upload. The build used Java 11 and Gradle 8.7 on an isolated branch at `735a139aa7ece2eb6896eb0aa4d9e227a353206b`, which differs from the tested source only by the build-request Markdown file.
- The maintainer tried the corrected JAR in RuneLite and reported that the issue appeared resolved on 25 December 2026. This is a positive manual smoke test, not a complete in-game regression or independent review.
- Suggested additional manual checks: remain on the welcome screen, enter the world, drag the board toward the viewport edge, close it, log out during dragging, hop worlds and check once-daily behavior. These scenarios are not all independently confirmed.
- The previous R82 documentation-only preparation did not alter compiled Java code. R83 contains new Java changes and has not been compiled or run in-game yet. The upstream review and install warning must refer to the exact commit in the intended submission repository after transfer. Do not claim approval until the Hub accepts it.

## Reviewer checklist / open questions

The roster includes offline members. The R83 client gates SYNC to Owner/Deputy Owner; the unchanged server still accepts any valid non-revoked pairing. This client-side check is not independent authorization. Clan-wide achievement export also includes other members. Please review these data scopes, disclosures, the organizer world policy, game chat hooks and automatic own KC reporting. We are retaining these features for this review and will adjust them if requested. Do not treat pairing as consent from every clan member. Existing users should re-pair to acknowledge expanded disclosure. Server-side authorization/retention/access/deletion and full live regression verification are not certified by this client-only pass.

Proposed Plugin Hub warning: This plugin submits your IP address to an independent third-party server (miednica.site) not controlled or verified by RuneLite developers. Optional features submit character names, pairing/session identifiers, clan roster names and ranks (including offline members), own boss kill counts, recruitment data (including organizer world when permitted), selected clan system achievement messages and manually shared screenshots. Screenshots may contain visible chat and other screen information.

See [privacy](PRIVACY.md), [network](docs/NETWORK.md), [architecture](docs/ARCHITECTURE.md) and [roster details](docs/CLAN-ROSTER-SYNC.md).

References: https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features ; https://github.com/runelite/runelite/wiki/Plugin-Hub-Review ; https://github.com/runelite/plugin-hub/pull/22576

No claim of Hub approval. This preparation does not update the existing Plugin Hub pull request or production backend.
