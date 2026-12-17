# Plugin Hub candidate review notes

Base: party-finder commit 78d89312b9c73ef8f17a180edd320fa1d6245529. The original development and main branches are not changed by this candidate.

## References

- https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features
- https://github.com/runelite/runelite/wiki/Plugin-Hub-Review
- https://github.com/runelite/example-plugin/blob/master/AGENTS.md
- https://github.com/runelite/plugin-hub/pull/22331 — original review of Radio Mennica
- https://github.com/runelite/plugin-hub/pull/22366 — earlier radio update
- https://github.com/runelite/plugin-hub/pull/21513 and https://github.com/runelite/plugin-hub/pull/21213 — related clan plugin reviews

## Changes in this candidate

- Replace Desktop.browse with LinkBrowser.browse; keep native Events and chat report actions available.
- Remove simulation/diagnostic generator and its overlay, mouse actions and hidden config from this branch. The development branch retains it.
- Restrict reporting to own achievements and require explicit opt-in; screenshot capture remains a separate opt-in and per-image user action.
- Add a separate opt-in for the new radio character-name synchronization; do not repeatedly export the same name.
- Restrict configured radio service to the Mennica HTTPS origin. Apply one User-Agent and owner-specific request tags to HTTP calls. Cancel pending calls and scheduled tasks on shutdown.
- Party Finder no longer reads the current game world or sends a character name with every heartbeat. The creator manually enters a planned meeting world, which is held constant for recruitment renewal. Create/join is voluntary, one team per participant; no world hopping or game input.
- Migrate the old rainbow color value to Kolorowy. Update documentation and descriptions.
- Strip angle brackets from remote radio chat text and recruitment strings; keep the plugin-generated chat markers separate.
- Keep network operations off the client thread; use the injected RuneLite HTTP and Gson instances.

## Install warning and existing users

The current Plugin Hub marker warns only about IP addresses. The candidate adds optional disclosures before newly introduced data-sending features are enabled. Do not silently expand the default data collection of the existing installation. Discuss the updated marker with RuneLite reviewers before submission. Proposed wording for discussion:

This plugin submits your IP address to a 3rd-party server (miednica.site) not controlled or verified by RuneLite developers. Optional features may submit your character name, recruitment information, own achievement system messages and manually shared screenshots.

The warning is shown at installation, not necessarily on update. This text is a proposal only; no Hub marker or upstream PR has been modified.

## Remaining review items

Network I/O and data exports remain sensitive. The acceptability of automatically reporting one's own achievements, manually supplied recruitment information, native chat rendering hooks and the custom parchment announcement overlay should be confirmed by reviewers. Meeting world is not live location; the current website API still returns recruitment rosters to callers with a valid-looking session token, and old client versions may still report live worlds. The website access controls and server data-retention/deletion policy need a separate review. The paired browser can retain the last synchronized name; end-to-end revocation/unpair is not implemented here.

The candidate uses the shared RuneLite OkHttp client. The configured initial URL is restricted to miednica.site; redirect behavior follows RuneLite's client, so production API endpoints must not redirect secret-bearing requests to another origin. Further review of this boundary is needed.

Some UI/rendering classes still contain compressed formatting from development. A dedicated readability pass and manual in-game validation are recommended before filing an upstream PR. A successful Gradle build is not Plugin Hub approval. Do not submit a Hub update before the maintainer decides whether the remaining functionality and opt-in design are acceptable.

## AI assistance

ChatGPT (OpenAI) assisted with the review, implementation and documentation. The repository maintainer should inspect the changes and report the scope of AI assistance in any eventual submission.
