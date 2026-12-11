package dev.chessduel;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The board uses the player's own inventory slots as extra board rows, so the real items are
 * stashed (memory + disk backup for crash recovery) while a board is open and restored afterwards.
 */
final class InventoryStore {
    private final ChessDuelPlugin plugin;
    private final File dir;
    private final Map<UUID, ItemStack[]> mem = new HashMap<>();

    InventoryStore(ChessDuelPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "stash");
        dir.mkdirs();
    }

    private File file(UUID id) {
        return new File(dir, id + ".bin");
    }

    void stash(Player p) {
        UUID id = p.getUniqueId();
        if (mem.containsKey(id)) return;
        ItemStack[] c = p.getInventory().getStorageContents();
        ItemStack[] copy = new ItemStack[c.length];
        for (int i = 0; i < c.length; i++) copy[i] = c[i] == null ? new ItemStack(Material.AIR) : c[i].clone();
        mem.put(id, copy);
        try {
            Files.write(file(id).toPath(), ItemStack.serializeItemsAsBytes(copy));
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not back up inventory of " + p.getName() + ": " + ex.getMessage());
        }
        p.getInventory().setStorageContents(new ItemStack[c.length]);
    }

    /** Restores the real inventory if one is stashed (memory first, then disk). Safe to call repeatedly. */
    void restore(Player p) {
        UUID id = p.getUniqueId();
        ItemStack[] c = mem.remove(id);
        File f = file(id);
        if (c == null && f.exists()) {
            try {
                c = ItemStack.deserializeItemsFromBytes(Files.readAllBytes(f.toPath()));
            } catch (IOException | RuntimeException ex) {
                plugin.getLogger().warning("Could not read inventory backup for " + p.getName() + ": " + ex.getMessage());
                return;
            }
        }
        if (c == null) return;
        int size = p.getInventory().getStorageContents().length;
        ItemStack[] fixed = new ItemStack[size];
        System.arraycopy(c, 0, fixed, 0, Math.min(size, c.length));
        p.getInventory().setStorageContents(fixed);
        f.delete();
    }
}
