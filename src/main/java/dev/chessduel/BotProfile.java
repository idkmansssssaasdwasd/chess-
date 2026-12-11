package dev.chessduel;

import org.bukkit.Material;

import java.util.UUID;

/** A computer opponent loaded from bots.yml. */
record BotProfile(String key, String name, int depth, int margin, int blunder, int rating, Material icon, String description) {
    UUID uuid() {
        return UUID.nameUUIDFromBytes(("ChessDuelBot:" + key).getBytes());
    }
}
