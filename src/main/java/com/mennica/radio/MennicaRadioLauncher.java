package com.mennica.radio;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Local development launcher for testing Mennica Radio in RuneLite.
 */
public class MennicaRadioLauncher
{
    public static void main(String[] args) throws Exception
    {
        ExternalPluginManager.loadBuiltin(MennicaRadioPlugin.class);
        RuneLite.main(args);
    }
}
