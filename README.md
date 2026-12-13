# Radio Mennica

Radio Mennica is a RuneLite plugin that connects Old School RuneScape players with the Radio Mennica website.

The plugin has been tested in-game, and all implemented features have been confirmed to work.

## Features

- Display the currently playing track in the RuneLite overlay.
- Show live playback progress by filling the track title with the selected color.
- Customize the overlay font size, font family, and progress color.
- Vote to skip the current track using the SKIP control.
- Receive radio, listener, and Discord announcements in RuneLite chat.
- Pair RuneLite with an active Radio Mennica browser session.
- Open the Radio Mennica website from the plugin's chat context menu.

The plugin does not play audio inside RuneLite. Audio playback takes place on the Radio Mennica website.

## Website connection

Website: https://miednica.site

The **MENNICA website URL** setting is empty by default. On a fresh installation, no website address is pre-filled in the RuneLite plugin settings. To connect, enter the website's HTTPS address without a trailing slash:

`https://miednica.site`

Then use **Connect to Mennica website** to pair RuneLite with the active radio session in your browser.

An active website session is required for SKIP votes to count. The website can remain open in a background browser tab. A single browser or browser profile is counted as one listener.

## External communication and privacy

The plugin communicates with the configured Radio Mennica website over HTTPS to retrieve the current track, playback progress, listener events, and announcements, and to support browser pairing and SKIP voting.

As with any HTTPS connection, the website server receives the connecting user's IP address. The plugin does not send RuneScape account credentials or the player's chat messages.

## License

This project is licensed under the BSD 2-Clause License.
