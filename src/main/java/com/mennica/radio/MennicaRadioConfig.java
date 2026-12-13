package com.mennica.radio;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

@ConfigGroup("mennica-radio")
public interface MennicaRadioConfig extends Config
{
    @ConfigSection(
        name = "Radio settings",
        description = "Main MENNICA Radio settings.",
        position = 0
    )
    String radioSettings = "radioSettings";

    @ConfigSection(
        name = "Chat channels",
        description = "Choose where MENNICA Radio announcements are displayed.",
        position = 1
    )
    String chatChannels = "chatChannels";

    @ConfigItem(
        keyName = "enabled",
        name = "Enable radio announcements",
        description = "Allow this plugin to contact the MENNICA website and display radio announcements.",
        warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
        section = radioSettings,
        position = 0
    )
    default boolean enabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "trackProgressOverlayEnabled",
        name = "Pasek postepu utworu na zywo.",
        description = "Fill the current track title with color according to live playback progress in the RuneLite overlay.",
        section = radioSettings,
        position = 5
    )
    default boolean trackProgressOverlayEnabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "discordAnnouncementsEnabled",
        name = "Discord announcements",
        description = "Show a notification in Private chat and Clan chat when a new Discord announcement is posted.",
        section = radioSettings,
        position = 4
    )
    default boolean discordAnnouncementsEnabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "trackTitleAnnouncementsEnabled",
        name = "Pokazuj tytul aktualnego utworu",
        description = "Show the current track title in Clan chat when the song changes.",
        section = radioSettings,
        position = 3
    )
    default boolean trackTitleAnnouncementsEnabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "listenerCountAnnouncementsEnabled",
        name = "Informuj o liczbie sluchaczy",
        description = "Send a Clan chat message whenever another listener joins MENNICA Radio.",
        section = radioSettings,
        position = 2
    )
    default boolean listenerCountAnnouncementsEnabled()
    {
        return true;
    }

    enum TrackOverlayFontSize { Malenka, Wienksza, Niedurza, Durza }

    @ConfigItem(keyName = "trackOverlayTitleEnabled", name = "Pokazuj tytul aktualnego utworu w overlayu",
        description = "Show or hide the current track title in the overlay.", section = radioSettings, position = 6)
    default boolean trackOverlayTitleEnabled() { return true; }

    @ConfigItem(keyName = "trackOverlaySkipEnabled", name = "Pokazuj Skip",
        description = "Show or hide the SKIP button in the overlay.", section = radioSettings, position = 7)
    default boolean trackOverlaySkipEnabled() { return true; }

    @ConfigItem(keyName = "trackOverlayFontSize", name = "Wielkosc czcionki",
        description = "Choose the current track title font size independently of the overlay height.",
        section = radioSettings, position = 8)
    default TrackOverlayFontSize trackOverlayFontSize() { return TrackOverlayFontSize.Niedurza; }

    @ConfigItem(
        keyName = "connectToWebsite",
        name = "Connect to Mennica website",
        description = "Click to pair RuneLite with the active radio session in your browser.",
        section = radioSettings,
        position = 6
    )
    default boolean connectToWebsite()
    {
        return false;
    }

    @ConfigItem(
        keyName = "serverUrl",
        name = "MENNICA website URL",
        description = "Base HTTPS URL of the MENNICA website, without a trailing slash.",
        section = radioSettings,
        position = 1
    )
    default String serverUrl()
    {
        return "";
    }

    @ConfigItem(
        keyName = "publicChatEnabled",
        name = "Public chat",
        description = "Show MENNICA Radio announcements in Public chat.",
        section = chatChannels,
        position = 0
    )
    default boolean publicChatEnabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "privateChatEnabled",
        name = "Private chat",
        description = "Show MENNICA Radio announcements in Private chat.",
        section = chatChannels,
        position = 1
    )
    default boolean privateChatEnabled()
    {
        return true;
    }

    @ConfigItem(
        keyName = "clanChatEnabled",
        name = "Clan chat",
        description = "Show MENNICA Radio announcements in Clan chat.",
        section = chatChannels,
        position = 2
    )
    default boolean clanChatEnabled()
    {
        return true;
    }
}
