# Clan roster sync — next-release feature, not the pending Plugin Hub candidate

## Contract
Owner: ClanRosterSync.java, called from MennicaRadioPlugin.onGameTick and onGameStateChanged.
- Scope: primary Polska clan only. RuneLite ClanSettings.getMembers() includes offline members. ClanSettings.titleForRank supplies the named configurable rank; fixed owner/deputy/admin titles use ClanRank constants.
- After opt-in and website pairing, wait for two consecutive matching full snapshots, including the local member and one owner. At most 50 game ticks while prerequisites hold. One POST attempt per game login; loading and hopping do not reset. Starting the plugin while already logged in allows one snapshot. No HTTP retries until next login, and no polling of the server for this feature.
- URL: POST https://miednica.site/api/clan/roster, Authorization: Bearer existing pairing token; body {"members":[{"name":"Example","rank":"Captain"}]}. No game worlds, online/activity, local identity field, clan join dates or chat.
- Only a pairing approved explicitly by a site administrator can write. A valid radio pairing alone is not authorization. To authorize, sign into the site as admin, pair the trusted plugin and approve the additional roster-specific prompt. Unpairing/replacing the pairing invalidates the grant. Do not infer identity or permission from game nick/rank.
- UI setting: Synchronizuj nicki i rangi klanu (default false). Disable or unpair cancels outstanding module-tagged HTTP; already accepted snapshot remains published. No new threads, polling tasks, external origins, or dependencies.
- Web server validates completeness heuristics and rejects empty, duplicate, malformed and unexpectedly small rosters. Last accepted data remains intact on failure. A client report is not independently verified by Jagex.
- The site reads one shared snapshot per page load; rank graphics use its existing local icon map and shared font-relative CSS. No data capture for unknown ranks beyond their title.
- See website repository menaakkpp-sys/konkurs-choinkowy feature/clan-rank-sync, docs/modules/clan-roster.md and docs/DESIGN-SYSTEM.md for frontend and API rules.

## Verification and release
Current pending Plugin Hub revision 787728ef5954fdfce014a1433d999f35d4c95655 is intentionally unchanged. This branch is separate. Before release, compile against current RuneLite, verify full roster data on a real login, no duplicate send after world hop, consent withdrawal and admin grant, and request appropriate review of added data disclosure. Don't claim private server access controls or Hub approval are verified just because source builds.

Verification 2026-12-18: source and API signatures inspected; JUnit test ClanRosterSyncTest added, but Gradle / wrapper is unavailable in this environment, so compilation and JUnit execution are not claimed. A real login, world hop, reconnect and opt-out against isolated preview data remain required. No Plugin Hub PR or release artifact was updated.
