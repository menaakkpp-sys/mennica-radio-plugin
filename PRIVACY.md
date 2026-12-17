# Radio Mennica — data and external communication

This document describes the client code in the Plugin Hub candidate, not an independently verified audit of the Mennica server's operational practices.

The external service is `https://miednica.site`. Requests use RuneLite's injected OkHttp client and identify the public plugin repository in the User-Agent. As with other HTTPS requests, the server receives the connecting IP address. The service is not controlled or verified by RuneLite developers.

| Feature | When enabled | Data sent by the plugin |
| --- | --- | --- |
| Radio announcements | Existing radio setting enabled and URL set | Event cursors and read-only requests for music, listeners and announcements |
| Browser pairing | Explicit connect action and browser confirmation | Random pairing code, hash of a random pairing token, then token for status and SKIP voting |
| Radio nickname | Separate opt-in, paired radio | Own character name and pairing token. Subsequent nickname updates are sent when the name or pairing changes, not on every status poll. |
| Party Finder | Separate opt-in | Random per-instance session token, requested action and recruitment identifier; own character name on create/join; activity, capacity and manually chosen meeting world when creating. The chosen meeting world is reused to renew the existing recruitment; the current world is not read. |
| Announcement board | Separate opt-in | Read-only requests for public event data and coffer balance; no character name is included |
| Own achievements | Separate opt-in and paired browser | Own character name, selected own system achievement message, parsed item, category, value, source, timestamp, pairing token and event digest |
| Screenshot Share | Separate setting, own achievements enabled, manual Share click | Screenshot PNG, pairing token, achievement ID and server-issued share token |
| Clan Chat filtering | Local setting | No network request; selected names can be stored in RuneLite configuration if requested |

Achievement reporting ignores other players' achievement messages. The candidate contains no diagnostic message generator. General player-written public/private/clan chat is not uploaded as a message feed. An explicitly shared screenshot can nevertheless contain visible chat, player names or other information; users should check their game view before choosing Share. Screenshots and achievements may be published on the clan website and Discord. Recruitment names and meeting information are visible to other users of Party Finder.

Disabling an optional feature stops its ongoing requests; an explicit Party Finder disable can send a final cancel/leave request to remove the user's recruitment or membership. Disabling nickname synchronization stops future updates but does not delete a previously stored nickname or unlink the paired browser. Removing the plugin does not automatically erase data already sent to the website.

Server-side retention, deletion requests, access controls and pairing revocation require confirmation by the service operator. Contact the project via https://github.com/menaakkpp-sys/mennica-radio-plugin/issues for questions or removal requests; do not post tokens or private account data in public issues.

The plugin does not request or transmit RuneScape or Jagex passwords or login credentials. Pairing tokens are application-specific secrets, not proof of game account ownership.
