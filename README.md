# Mennica Radio

RuneLite plugin that displays public radio announcements from the MENNICA OSRS clan website in the local RuneLite chatbox.

## Features

- Announces when the radio starts, reaches listener milestones, and becomes empty.
- Displays messages locally through RuneLite's chat API. It never types or sends messages as the player's character.
- Network polling is opt-in and disabled by default.
- Uses RuneLite's injected OkHttp client and performs network requests asynchronously.

## Setup

1. Install a Java 11 JDK and IntelliJ IDEA.
2. Open this repository as a Gradle project.
3. In the plugin configuration, enter the MENNICA website base URL using HTTPS, without a trailing slash.
4. Enable **Enable radio announcements**.

When enabled, the plugin requests `GET /api/radio/plugin/events?after=<event-id>` from the configured website every 15 seconds.

Expected response format:

```json
{
  "cursor": 42,
  "events": [
    {
      "id": 43,
      "message": "Ktoś rozkręca imprezkę!"
    }
  ]
}
```

The server-side endpoint must be deployed and available before announcements can be received. A first-time installation initializes its event cursor to the latest server event, so it does not replay old announcements.

## Privacy

When enabled, the plugin makes HTTPS requests to the configured MENNICA website. As with any HTTPS connection, that server receives the user's IP address. The plugin does not send RuneScape account credentials, character name, game state, or chat messages. The feature is disabled by default and requires explicit opt-in.

## Development status

The source project has been moved into this dedicated public repository. It still needs a successful Gradle build and in-client test before it is ready for a Plugin Hub submission.
