# Manual diagnostic checklist

1. Load only the diagnostic JAR; log in and confirm the panel is visible.
2. In LOCAL ONLY, exercise drop, raid, pet, collection log, other-player preview, KC and reset; no synthetic event should be sent to the service.
3. For an explicitly controlled end-to-end test, enable live submit, pair and opt in to achievement reporting. Use your own player, verify the site and Share behavior, and disable live submit after testing. Test data can persist on the site and Discord.
4. Restart and confirm live submit is off.
5. For normal use, restore the standard R83i2 JAR; no server changes are required.
