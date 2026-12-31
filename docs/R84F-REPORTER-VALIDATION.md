# R84f validation matrix (not executed)

Use isolated backend and synthetic CC fixtures only. No production writes.
For each simulated client use identical sanitized message and source timestamp,
distinct paired identities and a pinned roster. Never treat a local diagnostic
message as evidence that a real server CC broadcast occurred.

Cases:
- 1, 5, 10, 25, 50, 100 clients; owner present and absent.
- Owner POST remains immediate even with an earlier ACK; verify Share response.
- Owner absent: highest-ranked witness sends, others suppress only exact ACK.
- Missing ACK, socket disconnect, registry rejection: fallback by deadline.
- Different timestamp or message: different key, no cross-event suppression.
- Duplicate event, concurrent insert: one durable event row.
- Logout, clan change, token rotation, opt-out: no stale queued transmission.
- Invalid roster, 501 members, malformed ACK, legacy HTTP 400: no unrelated socket regression.
- Queue capacity and executor rejection: immediate fallback.
- Registry and ACK flags disabled: unchanged legacy API.
- Verify clan authorization separately; client-declared clan is not membership proof.

Measure POST count, D1 rows read/written, DO requests/messages, ACK latency,
fallback delay and owner Share availability. Record baseline and candidate
under identical conditions. Target one POST in healthy owner-present or
owner-absent case, not a guarantee under failure or differing event keys.
Rollback: disable ACK and registry flags, reconnect clients; revert candidate
commits or return to diagnostic parent. Do not deploy until authorized.
