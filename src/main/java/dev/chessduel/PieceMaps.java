package dev.chessduel;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Chess squares drawn as map items, so the real piece artwork shows up in inventory slots with no
 * resource pack. Each distinct square picture (background + piece + hint dot) is one map; the ids are
 * remembered in maps.yml so restarts reuse them instead of creating new maps.
 * Maps sitting in a container don't get their pixels sent by the server, so each player is "primed"
 * once per session by briefly holding every map in their real inventory.
 */
final class PieceMaps {
    static final String[] PIECES = {"wp", "wn", "wb", "wr", "wq", "wk", "bp", "bn", "bb", "br", "bq", "bk"};

    // colours chosen to sit on exact map-palette entries (so they don't get dithered/shifted)
    private static final Color LIGHT = new Color(220, 217, 211), DARK = new Color(109, 153, 48);
    private static final Color LAST_L = new Color(216, 205, 66), LAST_D = new Color(186, 110, 44);
    private static final Color DOT = new Color(110, 54, 154), CHECK = new Color(255, 0, 0);

    private final ChessDuelPlugin plugin;
    private final File file;
    private final YamlConfiguration yaml;
    private final Map<String, BufferedImage> pieceImg = new HashMap<>();
    private final Map<String, MapView> views = new LinkedHashMap<>();
    private final Set<UUID> primed = new HashSet<>();
    private boolean ready;

    PieceMaps(ChessDuelPlugin plugin) throws IOException {
        System.setProperty("java.awt.headless", "true");
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "maps.yml");
        this.yaml = YamlConfiguration.loadConfiguration(file);
        for (String p : PIECES) {
            try (InputStream in = plugin.getResource("pieces/" + p + ".png")) {
                if (in == null) throw new IOException("missing pieces/" + p + ".png in the jar");
                pieceImg.put(p, ImageIO.read(in));
            }
        }
        for (String key : allKeys()) views.put(key, obtain(key));
        yaml.save(file);
        ready = true;
    }

    boolean ready() {
        return ready;
    }

    static String key(String bg, String piece, String hint) {
        return bg + "_" + piece + "_" + hint;
    }

    private static List<String> allKeys() {
        List<String> keys = new ArrayList<>();
        for (String bg : new String[]{"l", "d", "ll", "ld"}) {
            keys.add(key(bg, "x", "-"));
            keys.add(key(bg, "x", "dot"));
            for (String p : PIECES) keys.add(key(bg, p, "-"));
        }
        for (String bg : new String[]{"cl", "cd"}) {
            keys.add(key(bg, "wk", "-"));
            keys.add(key(bg, "bk", "-"));
        }
        return keys;
    }

    // ------------------------------------------------------------------ map creation

    private MapView obtain(String key) {
        MapView v = null;
        String path = "maps." + key;
        if (yaml.contains(path)) v = Bukkit.getMap(yaml.getInt(path));
        if (v == null) {
            v = Bukkit.createMap(Bukkit.getWorlds().get(0));
            yaml.set(path, v.getId());
        }
        for (MapRenderer r : new ArrayList<>(v.getRenderers())) v.removeRenderer(r);
        v.addRenderer(new StaticImage(compose(key)));
        v.setTrackingPosition(false);
        v.setUnlimitedTracking(false);
        v.setLocked(true);
        return v;
    }

    private BufferedImage compose(String key) {
        String[] parts = key.split("_");
        String bg = parts[0], piece = parts[1], hint = parts[2];
        Color base = switch (bg) {
            case "l", "cl" -> LIGHT;
            case "d", "cd" -> DARK;
            case "ll" -> LAST_L;
            default -> LAST_D;
        };
        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (bg.startsWith("c")) {
            g.setColor(base);
            g.fillRect(0, 0, 128, 128);
            g.setPaint(new RadialGradientPaint(new Point2D.Float(64, 64), 78f, new float[]{0f, 0.55f, 1f},
                    new Color[]{CHECK, new Color(CHECK.getRed(), CHECK.getGreen(), CHECK.getBlue(), 150),
                            new Color(base.getRed(), base.getGreen(), base.getBlue(), 0)}));
            g.fillRect(0, 0, 128, 128);
        } else {
            g.setColor(base);
            g.fillRect(0, 0, 128, 128);
        }
        BufferedImage pi = pieceImg.get(piece);
        if (pi != null) g.drawImage(pi, 0, 0, 128, 128, null);
        if (hint.equals("dot")) {
            g.setColor(DOT);
            g.fillOval(46, 46, 36, 36);
        }
        g.dispose();
        return img;
    }

    private static final class StaticImage extends MapRenderer {
        private final BufferedImage image;
        private boolean drawn;

        StaticImage(BufferedImage image) {
            super(false);
            this.image = image;
        }

        @Override
        public void render(MapView map, MapCanvas canvas, Player player) {
            if (drawn) return;
            canvas.drawImage(0, 0, image);
            drawn = true;
        }
    }

    // ------------------------------------------------------------------ items

    private static ItemStack mapItem(MapView v) {
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        it.editMeta(MapMeta.class, m -> m.setMapView(v));
        return it;
    }

    /** Fresh item showing the requested square picture, or null if that combination isn't available. */
    ItemStack item(String bg, String piece, String hint) {
        MapView v = views.get(key(bg, piece, hint));
        return v == null ? null : mapItem(v);
    }

    /** Once per session, hold every map in the real inventory for a moment so the client receives its pixels. */
    void prime(Player p, BooleanSupplier alive, Runnable then) {
        if (!ready || primed.contains(p.getUniqueId())) {
            then.run();
            return;
        }
        List<ItemStack> all = new ArrayList<>();
        for (MapView v : views.values()) all.add(mapItem(v));
        primeStep(p, all, 0, alive, then);
    }

    private void primeStep(Player p, List<ItemStack> all, int from, BooleanSupplier alive, Runnable then) {
        if (!p.isOnline() || !alive.getAsBoolean()) return;
        if (from >= all.size()) {
            p.getInventory().setStorageContents(new ItemStack[36]);
            primed.add(p.getUniqueId());
            then.run();
            return;
        }
        ItemStack[] batch = new ItemStack[36];
        for (int i = 0; i < 36 && from + i < all.size(); i++) batch[i] = all.get(from + i);
        p.getInventory().setStorageContents(batch);
        Bukkit.getScheduler().runTaskLater(plugin, () -> primeStep(p, all, from + 36, alive, then), 5L);
    }

    void forget(UUID id) {
        primed.remove(id);
    }
}
