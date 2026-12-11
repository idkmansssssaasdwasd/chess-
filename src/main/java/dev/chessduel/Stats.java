package dev.chessduel;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player results: [played, won, lost, drawn]. */
final class Stats {
    private final ChessDuelPlugin plugin;
    private final File file;
    private final Map<UUID, int[]> data = new HashMap<>();

    Stats(ChessDuelPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        var sec = y.getConfigurationSection("players");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            try {
                data.put(UUID.fromString(k), new int[]{
                        sec.getInt(k + ".played"), sec.getInt(k + ".won"),
                        sec.getInt(k + ".lost"), sec.getInt(k + ".drawn")});
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    int[] get(UUID id) {
        int[] d = data.get(id);
        return d == null ? new int[4] : d.clone();
    }

    /** winner: 1 = white, -1 = black, 0 = draw. */
    void record(UUID white, UUID black, int winner) {
        int[] w = data.computeIfAbsent(white, k -> new int[4]);
        int[] b = data.computeIfAbsent(black, k -> new int[4]);
        w[0]++;
        b[0]++;
        if (winner == 1) {
            w[1]++;
            b[2]++;
        } else if (winner == -1) {
            b[1]++;
            w[2]++;
        } else {
            w[3]++;
            b[3]++;
        }
        save();
    }

    /** result for the human: 1 win, -1 loss, 0 draw. */
    void recordSolo(UUID id, int result) {
        int[] d = data.computeIfAbsent(id, k -> new int[4]);
        d[0]++;
        if (result == 1) d[1]++;
        else if (result == -1) d[2]++;
        else d[3]++;
        save();
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (var e : data.entrySet()) {
            String k = "players." + e.getKey();
            int[] d = e.getValue();
            y.set(k + ".played", d[0]);
            y.set(k + ".won", d[1]);
            y.set(k + ".lost", d[2]);
            y.set(k + ".drawn", d[3]);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save stats: " + ex.getMessage());
        }
    }
}
