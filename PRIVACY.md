# Client data disclosure

All service requests start at https://miednica.site, including the shared WebSocket upgrade. The server receives IP addresses and is not controlled or verified by RuneLite developers. The client uses RuneLite's injected HTTP client, a repository-identifying User-Agent and disables redirects.

| Feature | Data |
| --- | --- |
| Radio | Explicit opt-in for notifications (default off); read-only event cursors, track and listener state |
| Pairing and SKIP | Random pairing code, token hash/token, own game nickname, track ID and timestamp. Explicit checkbox consent; uncheck revokes the token and nickname. |
| Party Finder | Session token, voluntary action, character name when creating/joining, activity and capacity, current organizer world only during own recruitment, hidden for PvP and high-risk worlds. Recruitment data is visible to other users. |
| Clan roster (manual SYNC) | Paired clan Owner or Deputy Owner's authentication token and complete Polska clan member names and rank titles, including offline members; may be published. |
| Boss Week | Automatically on supported own KC messages while radio and pairing are enabled: token, own nickname, boss, cumulative count, event time and contest ID for the legacy path. |
| Board | Read-only public event and coffer requests |
| Achievement reporting | Explicit opt-in; configured clan's selected system drop/raid/pet/collection log messages, names, item, value, category, source, timestamp, pairing token and event digest. May be published on website and Discord. No ordinary chat feed. |
| Screenshot Share | Separately enabled, manual Share on own achievement only: screenshot PNG, pairing token, achievement ID and share token. Can include visible chat and other screen information. Pending shares are bound to player, clan and pairing token; changing session/consent invalidates pending requests. |
| Clan Chat filter | Local configuration only, no network export. |

Unchecking pairing disables local SKIP and reporting immediately; server revocation retries if unavailable. Previously published achievements and screenshots are not removed automatically. Server retention/deletion and access controls require separate operator confirmation. Contact repository issues for privacy questions without sharing private tokens. No RuneScape login credentials are requested or sent.

## Roster and Boss Week details

The paired Polska clan Owner or Deputy Owner explicitly clicks **SYNC** in Clan > Settings. The primary Polska ClanSettings roster (including offline members) is read locally; only character names and rank titles are posted with the pairing token as a Bearer credential. The client checks the local player's Owner or Deputy Owner rank on click and again before upload, validates a single owner and unique names, caps the input at 500 members and waits for two identical snapshots, with at most 50 eligible game ticks. No presence, ordinary chat, periodic roster upload, or automatic retry. Another explicit SYNC can be requested after completion. Logout/token change/unpairing reset or cancel work. The client-side rank gate is not proof of game identity or a security boundary. The unchanged backend still allows any active non-revoked pairing to submit a valid roster; server-side authorization, visibility and consent for other members remain open review items.

When radio notifications and website pairing are enabled, Boss Week reads supported local GAMEMESSAGE/SPAM kill-count messages for the logged-in character. It sends the pairing token, own character name, boss, cumulative KC and event time to the clan contest service. No combat automation, other players' KC or periodic KC polling. A bounded queue (32) and in-flight guard serialize submissions; the direct endpoint falls back to the existing session + KC endpoints on 404/405/501, with a ten-minute compatibility window. The website determines contest eligibility and credit; this is not proof of game authenticity.

Pairing consent covers Boss Week and the manual roster action. Existing users should re-pair to acknowledge any expanded disclosure. The service's retention, access and deletion policies require operator confirmation.
