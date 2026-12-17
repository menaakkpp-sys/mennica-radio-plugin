# Radio Mennica

Radio Mennica is designed for the Mennica Old School RuneScape clan. Anyone can use the radio and local chat tools. The plugin and the Mennica service are third-party projects, not affiliated with or verified by RuneLite or Jagex.

## Features

- Radio track title, playback progress, local listener and Discord announcements, and website SKIP voting. Music is played on the website, not in RuneLite.
- Optional browser pairing and character-name synchronization for radio queue requests.
- Optional Party Finder for voluntary player recruitment. Create a recruitment with an activity, capacity and **manually entered meeting world**; join or leave through the panel or the local recruitment messages. This is not a world tracker or an in-game party automation tool.
- Optional local Clan Chat filtering by character name.
- Optional read-only clan announcement board showing public events and the Mennica coffer. Use the extra right-click action on Clan Settings > Events or the configured login display. The original game action remains available.
- Optional reporting of **your own** drop, raid drop, pet and collection log system messages, and separately enabled, manually triggered screenshot sharing.

No automatic game input, outgoing game chat, world hopping, movement, combat or game packet manipulation is performed. Announcements are local RuneLite messages; other players do not receive them through the game server.

## First use

The plugin is disabled by default. To use the radio, enable the plugin, enter `https://miednica.site` in the website URL setting and enable radio announcements. Other configured hosts are rejected. Open the website radio and use Connect to Mennica website to pair; log into the character before pairing. Confirm the connection in the browser. Enable Synchronizuj nick radia separately if you want the website to use your character name. Existing users need to explicitly enable this new option. A paired website may retain a previously synchronized nickname when the option is disabled.

Party Finder, announcement board, own-achievement reporting, nickname synchronization, and screenshot sharing are individually disabled by default. Their settings explain external communication. Screenshot sharing requires both achievement reporting and the Share setting; the user must click Share for each capture.

## External communication

See [PRIVACY.md](PRIVACY.md) for what is transmitted, when, to whom, and what remains local. The service receives the connecting IP address. RuneLite and Jagex do not control or verify the Mennica service. Character names are read from the logged-in game client; they are not independently authenticated by Jagex for the website.

## Development

Java 11; use `gradle run` with the development launcher. The public-release candidate excludes the diagnostic message generator. The original development branch retains diagnostic functionality for development work. See [PLUGIN_HUB_REVIEW.md](PLUGIN_HUB_REVIEW.md) for the candidate's review scope and remaining questions.

## License

BSD 2-Clause. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
