# Network interface and review notes

Origin: https://miednica.site. All four network modules use MennicaNetwork.request(owner), the repository User-Agent, and a reused redirect-disabled client derived from RuneLite's injected OkHttpClient.

## Endpoints

| Method / path | Module | Trigger / interval | Purpose |
| --- | --- | --- | --- |
| GET /api/radio/plugin/events | Radio | 15 s, initial 3 s | Radio event cursor |
| GET /api/radio/plugin/listener-events | Radio | 15 s, initial 5 s | Listener event cursor |
| GET /api/radio/plugin/discord-events | Radio | 15 s, initial 9 s | Discord event cursor |
| GET /api/radio/plugin/current-track | Radio | 2 s, initial 2 s | Track and playback state |
| POST /api/radio/plugin/skip-status | Radio | 2 s, initial 3 s | Paired playback vote status |
| POST /api/radio/plugin/pair/start | Radio | Explicit connect | Random code, token hash, game nickname |
| GET /api/radio/plugin/pair/status | Radio | 2 s, initial 1 s; pending only | Confirmation by code digest |
| POST /api/radio/plugin/status | Radio | 2 s, initial 2 s; paired only | Paired listener and changed nickname |
| POST /api/radio/plugin/skip | Radio | Explicit SKIP | Vote for current video/playback instance |
| POST /api/radio/plugin/pair/revoke | Radio | 5 s, initial 1 s; queued only | Revoke pairing secret |
| POST /api/party-finder | Party Finder | List 5 s, initial 2 s; user actions and logout cleanup | Recruitment create/join/leave/cancel/list |
| GET /api/clan-coffer | Announcement board | On load; 15 s refresh while open, checked by 5 s poll | Public coffer value |
| GET /api/discord/calendar | Announcement board | Board load | Public event list |
| POST /api/clan/achievements/events | Achievements | Supported clan system event and consent | Record selected achievement |
| POST /api/clan/drops/share | Achievements | Matching manual Share capture | Upload PNG using pairing and share tokens |

Intervals are scheduler delays, not guaranteed network frequencies. Configuration, login state, active pairing, in-flight guards and response latency determine actual traffic. The maintenance change reuses the derived HTTP client instead of creating one for each request; no timing changes or measured speedup are claimed.

## Data boundary and failure handling

Radio tracks feed cursors separately. In-flight flags prevent overlapping radio polls; Party Finder uses a single executor. Board fetches coffer/calendar independently and checks session epoch before applying results. Achievement reporting checks consent and configured clan; Share uses a pending owner token. Revocation is persisted for retry until a successful response.

Responses are untrusted: the code checks response status and expected fields in many paths, but this is not a complete schema validation audit. The backend is a distinct security boundary. Server-side authorization, rate limiting, retention, token revocation races, screenshot access and roster visibility need separate review before publication.

Never log secret-bearing payloads. Do not bypass the fixed origin or redirect policy. See ../PRIVACY.md for disclosure; no credentials for the game itself are requested.


## Paired clan roster synchronization
Pairing enables one complete Polska clan roster snapshot after pairing and once per game login (names and rank titles only). No separate toggle, presence data, periodic server polling or retries. The website accepts writes from every active pairing token; unpairing revokes access. Existing paired users should re-pair to acknowledge the expanded disclosure before release. See docs/CLAN-ROSTER-SYNC.md.


## Optimization branch: radio snapshot
`POST /api/radio/plugin/snapshot` replaces six periodic radio reads with one 5-second job (12 requests/min in steady state, compared with up to 102/min). Track and event streams are requested only with radio notifications enabled; listener and Discord cursors retain their individual setting gates. The pairing token and changed nickname are included only with explicit website consent; with notifications disabled a paired client requests status only. Initial cursor -1 and pagination semantics remain unchanged. A snapshot has independent section statuses so a failed feed does not suppress working sections. Manual SKIP and pairing/revocation routes are independent. Snapshot requests are owner-tagged and non-overlapping; transient errors back off to 60 seconds. Only an explicit HTTP 404, 405 or 501 switches back to the original polling schedules for that plugin session. Requires the matching backend before savings occur; no production deployment or Plugin Hub submission.


## Playback telemetry cadence
Matching website candidate posts playback progress every 15 seconds while playing and on relevant state/position changes. The overlay interpolates the last sample locally for at most 30 seconds (15 s heartbeat + 5 s plugin poll + 10 s tolerance), clamps at track duration and freezes when stale. Paused samples never extrapolate. No extra plugin requests or endpoint changes.
