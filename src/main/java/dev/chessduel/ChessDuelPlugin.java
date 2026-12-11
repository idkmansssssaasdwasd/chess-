package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class ChessDuelPlugin extends JavaPlugin implements Listener, TabExecutor {
    private record Invite(UUID from, TimeControl mode, long expires) {
    }

    final Map<UUID, BoardView> views = new HashMap<>();
    final Map<UUID, Game> active = new HashMap<>();
    final List<Game> games = new ArrayList<>();
    private final Map<UUID, Invite> invites = new HashMap<>();

    private Stats stats;
    private InventoryStore store;
    private PieceMaps maps;
    Material lightMat, darkMat, hintMat, lastMat;
    final Set<CheckmateAnimation> animations = new HashSet<>();
    private final List<BotProfile> bots = new ArrayList<>();

    List<BotProfile> bots() {
        return bots;
    }

    Stats stats() {
        return stats;
    }

    /** Null when map pieces are disabled or unavailable (the board then uses plain vanilla items). */
    PieceMaps maps() {
        return maps;
    }

    InventoryStore inv() {
        return store;
    }

    long disconnectForfeitMs() {
        return getConfig().getLong("disconnect-forfeit-seconds", 60) * 1000L;
    }

    long firstMoveTimeoutMs() {
        return getConfig().getLong("first-move-timeout-seconds", 60) * 1000L;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        lightMat = mat("board.light-square", Material.WHITE_STAINED_GLASS_PANE);
        darkMat = mat("board.dark-square", Material.GREEN_STAINED_GLASS_PANE);
        hintMat = mat("board.move-hint", Material.MAGENTA_STAINED_GLASS_PANE);
        lastMat = mat("board.last-move", Material.ORANGE_STAINED_GLASS_PANE);
        loadBots();
        stats = new Stats(this);
        store = new InventoryStore(this);
        if (getConfig().getBoolean("map-pieces", true)) {
            try {
                maps = new PieceMaps(this);
            } catch (Throwable t) {
                maps = null;
                getLogger().warning("Map piece artwork unavailable, using plain items instead: " + t);
            }
        }
        for (String c : List.of("chessduel", "chessmatch", "chessinvite", "chessrankings", "spectatechessmatch", "chessboard")) {
            PluginCommand pc = getCommand(c);
            if (pc != null) {
                pc.setExecutor(this);
                pc.setTabCompleter(this);
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Game g : new ArrayList<>(games)) g.tick();
        }, 10L, 10L);
    }

    @Override
    public void onDisable() {
        for (CheckmateAnimation a : new ArrayList<>(animations)) a.finishNow();
        for (BoardView v : new ArrayList<>(views.values())) {
            v.dispose();
            v.player.closeInventory();
        }
        if (stats != null) stats.save();
    }

    private Material mat(String path, Material def) {
        Material m = Material.matchMaterial(getConfig().getString(path, def.name()));
        return m == null ? def : m;
    }

    void closeView(Player p) {
        BoardView v = views.get(p.getUniqueId());
        if (v == null) return;
        v.dispose();
        p.closeInventory();
    }

    void finish(Game g) {
        games.remove(g);
        active.remove(g.white, g);
        active.remove(g.black, g);
    }

    // ------------------------------------------------------------------ commands

    private static Component err(String s) {
        return Component.text(s, NamedTextColor.RED);
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("These commands can only be used by players.");
            return true;
        }
        switch (cmd.getName().toLowerCase()) {
            case "chessduel" -> duel(p, a);
            case "chessinvite" -> inviteReply(p, a);
            case "chessmatch" -> botCommand(p, a);
            case "chessrankings" -> rankings(p, a);
            case "spectatechessmatch" -> {
                if (active.containsKey(p.getUniqueId())) p.sendMessage(err("You can't spectate while you are in a match."));
                else SpectateMenu.open(this, p);
            }
            case "chessboard" -> {
                Game g = active.get(p.getUniqueId());
                if (g == null) p.sendMessage(err("You are not in a match."));
                else BoardView.open(this, p, g, false);
            }
            default -> {
            }
        }
        return true;
    }

    private void duel(Player p, String[] a) {
        if (a.length < 1) {
            p.sendMessage(err("Usage: /chessduel <player> [mode]"));
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            p.sendMessage(err("That player is not online."));
            return;
        }
        if (t.getUniqueId().equals(p.getUniqueId())) {
            p.sendMessage(err("You can't challenge yourself."));
            return;
        }
        if (active.containsKey(p.getUniqueId())) {
            p.sendMessage(err("You are already in a match."));
            return;
        }
        if (active.containsKey(t.getUniqueId())) {
            p.sendMessage(err(t.getName() + " is already in a match."));
            return;
        }
        if (a.length >= 2) {
            TimeControl m = TimeControl.parse(a[1]);
            if (m == null) {
                StringBuilder sb = new StringBuilder();
                for (TimeControl tc : TimeControl.values()) sb.append(sb.length() > 0 ? ", " : "").append(tc.name().toLowerCase());
                p.sendMessage(err("Unknown mode. Available: " + sb));
                return;
            }
            sendInvite(p, t, m);
        } else {
            String title = "\u265f Challenge " + t.getName();
            ModeMenu.open(this, p, title, mode -> {
                if (!t.isOnline()) p.sendMessage(err("That player went offline."));
                else sendInvite(p, t, mode);
            });
        }
    }

    void sendInvite(Player from, Player to, TimeControl mode) {
        if (active.containsKey(from.getUniqueId()) || active.containsKey(to.getUniqueId())) {
            from.sendMessage(err("One of you is already in a match."));
            return;
        }
        long expire = getConfig().getLong("invite-expire-seconds", 60) * 1000L;
        invites.put(to.getUniqueId(), new Invite(from.getUniqueId(), mode, System.currentTimeMillis() + expire));
        Component accept = Component.text("[ACCEPT]", NamedTextColor.GREEN, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/chessinvite accept " + from.getUniqueId()))
                .hoverEvent(HoverEvent.showText(Component.text("Click to accept the match", NamedTextColor.GREEN)));
        Component deny = Component.text("[DENY]", NamedTextColor.RED, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/chessinvite deny " + from.getUniqueId()))
                .hoverEvent(HoverEvent.showText(Component.text("Click to decline", NamedTextColor.RED)));
        to.sendMessage(Component.text()
                .append(Component.text(from.getName(), NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.text(" has sent you a chess match invite ", NamedTextColor.GRAY))
                .append(Component.text("(" + mode.display + " " + mode.label() + ") ", NamedTextColor.AQUA))
                .append(accept).append(Component.space()).append(deny).build());
        from.sendMessage(Component.text("Chess invite sent to " + to.getName() + " (" + mode.display + " " + mode.label() + ").", NamedTextColor.GRAY));
    }

    private void inviteReply(Player me, String[] a) {
        if (a.length < 2) return;
        Invite inv = invites.get(me.getUniqueId());
        if (inv == null || !inv.from().toString().equals(a[1]) || System.currentTimeMillis() > inv.expires()) {
            me.sendMessage(err("That invite is no longer valid."));
            return;
        }
        invites.remove(me.getUniqueId());
        Player from = Bukkit.getPlayer(inv.from());
        if (from == null) {
            me.sendMessage(err("The player who invited you went offline."));
            return;
        }
        if (a[0].equalsIgnoreCase("accept")) {
            if (active.containsKey(me.getUniqueId()) || active.containsKey(from.getUniqueId())) {
                me.sendMessage(err("One of you is already in a match."));
                return;
            }
            Component ok = Component.text("Invite accepted", NamedTextColor.GREEN, TextDecoration.BOLD);
            from.sendMessage(ok);
            from.sendActionBar(ok);
            startGame(from, me, inv.mode());
        } else {
            Component no = Component.text("Invite denied", NamedTextColor.RED, TextDecoration.BOLD);
            from.sendMessage(no);
            from.sendActionBar(no);
            me.sendMessage(Component.text("You denied the invite from " + from.getName() + ".", NamedTextColor.GRAY));
        }
    }

    private void startGame(Player a, Player b, TimeControl mode) {
        boolean aWhite = ThreadLocalRandom.current().nextBoolean();
        Player w = aWhite ? a : b, bl = aWhite ? b : a;
        Game g = new Game(this, w.getUniqueId(), w.getName(), bl.getUniqueId(), bl.getName(), mode);
        games.add(g);
        active.put(w.getUniqueId(), g);
        active.put(bl.getUniqueId(), g);
        w.sendMessage(Component.text("Match started! You are White.", NamedTextColor.GOLD));
        bl.sendMessage(Component.text("Match started! You are Black.", NamedTextColor.GOLD));
        BoardView.open(this, w, g, false);
        BoardView.open(this, bl, g, false);
    }

    private void rankings(Player p, String[] a) {
        Map<UUID, OfflinePlayer> all = new LinkedHashMap<>();
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) all.put(o.getUniqueId(), o);
        for (Player o : Bukkit.getOnlinePlayers()) all.put(o.getUniqueId(), o);
        int min = Math.max(1, getConfig().getInt("rankings-min-matches", 1));
        List<OfflinePlayer> list = new ArrayList<>(all.values());
        list.removeIf(o -> stats.get(o.getUniqueId())[0] < min);
        if (list.isEmpty()) {
            p.sendMessage(Component.text("No ranked players yet \u2014 play at least " + min + " match" + (min == 1 ? "" : "es") + " to appear here.", NamedTextColor.GRAY));
            return;
        }
        list.sort((x, y) -> {
            int[] sx = stats.get(x.getUniqueId()), sy = stats.get(y.getUniqueId());
            if (sx[1] != sy[1]) return Integer.compare(sy[1], sx[1]);
            if (sx[2] != sy[2]) return Integer.compare(sx[2], sy[2]);
            if (sx[0] != sy[0]) return Integer.compare(sy[0], sx[0]);
            return String.valueOf(x.getName()).compareToIgnoreCase(String.valueOf(y.getName()));
        });
        int per = 10, pages = Math.max(1, (list.size() + per - 1) / per), page = 1;
        if (a.length > 0) {
            try {
                page = Math.max(1, Math.min(pages, Integer.parseInt(a[0])));
            } catch (NumberFormatException ignored) {
            }
        }
        p.sendMessage(Component.text("\u265f Chess Rankings \u2014 page " + page + "/" + pages, NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("  (min. " + min + " match" + (min == 1 ? "" : "es") + ")", NamedTextColor.DARK_GRAY)));
        for (int i = (page - 1) * per; i < Math.min(list.size(), page * per); i++) {
            OfflinePlayer o = list.get(i);
            int[] s = stats.get(o.getUniqueId());
            String name = o.getName() != null ? o.getName() : o.getUniqueId().toString().substring(0, 8);
            p.sendMessage(Component.text()
                    .append(Component.text("#" + (i + 1) + " ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(name, o.isOnline() ? NamedTextColor.GREEN : NamedTextColor.WHITE))
                    .append(Component.text("  Played ", NamedTextColor.GRAY)).append(Component.text(s[0], NamedTextColor.WHITE))
                    .append(Component.text("  Won ", NamedTextColor.GRAY)).append(Component.text(s[1], NamedTextColor.GREEN))
                    .append(Component.text("  Lost ", NamedTextColor.GRAY)).append(Component.text(s[2], NamedTextColor.RED))
                    .append(Component.text("  Draw ", NamedTextColor.GRAY)).append(Component.text(s[3], NamedTextColor.YELLOW))
                    .build());
        }
        if (pages > 1) p.sendMessage(Component.text("Use /chessrankings <page> to see more.", NamedTextColor.DARK_GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (cmd.getName().equalsIgnoreCase("chessmatch")) {
            if (a.length == 1) {
                for (BotProfile b : bots) if (b.key().startsWith(a[0].toLowerCase())) out.add(b.key());
            } else if (a.length == 2) {
                for (TimeControl t : TimeControl.values()) if (t.name().toLowerCase().startsWith(a[1].toLowerCase())) out.add(t.name().toLowerCase());
            }
            return out;
        }
        if (!cmd.getName().equalsIgnoreCase("chessduel")) return List.of();
        if (a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase().startsWith(a[0].toLowerCase())) out.add(p.getName());
        } else if (a.length == 2) {
            for (TimeControl t : TimeControl.values()) if (t.name().toLowerCase().startsWith(a[1].toLowerCase())) out.add(t.name().toLowerCase());
        }
        return out;
    }


    // ------------------------------------------------------------------ bots

    private void loadBots() {
        File f = new File(getDataFolder(), "bots.yml");
        if (!f.exists()) saveResource("bots.yml", false);
        bots.clear();
        var sec = YamlConfiguration.loadConfiguration(f).getConfigurationSection("bots");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            var b = sec.getConfigurationSection(key);
            if (b == null) continue;
            Material icon = Material.matchMaterial(b.getString("icon", "PAWN"));
            if (icon == null) icon = Material.WHITE_CANDLE;
            bots.add(new BotProfile(key.toLowerCase(), b.getString("name", key),
                    b.getInt("depth", 2), b.getInt("margin", 0), b.getInt("blunder", 0),
                    b.getInt("rating", 1000), icon, b.getString("description", "")));
        }
    }

    private void botCommand(Player p, String[] a) {
        if (active.containsKey(p.getUniqueId())) {
            p.sendMessage(err("You are already in a match."));
            return;
        }
        if (bots.isEmpty()) {
            p.sendMessage(err("No bots are configured (see bots.yml)."));
            return;
        }
        if (a.length == 0) {
            BotMenu.open(this, p);
            return;
        }
        String q = a[0].toLowerCase().replace("_", " ");
        BotProfile found = null;
        for (BotProfile b : bots) if (b.key().equals(a[0].toLowerCase()) || b.name().toLowerCase().equals(q)) found = b;
        if (found == null) {
            p.sendMessage(err("Unknown bot. Use /chessmatch to see the list."));
            return;
        }
        if (a.length >= 2) {
            TimeControl m = TimeControl.parse(a[1]);
            if (m == null) {
                p.sendMessage(err("Unknown mode."));
                return;
            }
            startBotGame(p, found, m);
        } else pickBotMode(p, found);
    }

    void pickBotMode(Player p, BotProfile b) {
        ModeMenu.open(this, p, "\u265f " + b.name() + " (~" + b.rating() + ")", mode -> startBotGame(p, b, mode));
    }

    private void startBotGame(Player p, BotProfile b, TimeControl mode) {
        if (!p.isOnline() || active.containsKey(p.getUniqueId())) return;
        boolean humanWhite = ThreadLocalRandom.current().nextBoolean();
        UUID botId = b.uuid();
        Game g = humanWhite
                ? new Game(this, p.getUniqueId(), p.getName(), botId, b.name(), mode)
                : new Game(this, botId, b.name(), p.getUniqueId(), p.getName(), mode);
        g.bot = b;
        g.botSide = humanWhite ? -1 : 1;
        games.add(g);
        active.put(p.getUniqueId(), g);
        p.sendMessage(Component.text("Match started against " + b.name() + "! You are " + (humanWhite ? "White." : "Black."), NamedTextColor.GOLD));
        BoardView.open(this, p, g, false);
        g.maybeBotMove();
    }

    // ------------------------------------------------------------------ listeners

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (h instanceof BoardView.Holder bh) {
            e.setCancelled(true);
            ClickType ct = e.getClick();
            if (ct == ClickType.DOUBLE_CLICK || ct == ClickType.NUMBER_KEY || ct == ClickType.DROP || ct == ClickType.CONTROL_DROP) return;
            int raw = e.getRawSlot();
            if (raw < 0 || raw >= 72) return;
            bh.view.click(raw / 9, raw % 9);
        } else if (h instanceof ModeMenu mm) {
            e.setCancelled(true);
            if (e.getClickedInventory() == e.getView().getTopInventory() && e.getWhoClicked() instanceof Player p) mm.click(e.getSlot(), p);
        } else if (h instanceof BotMenu bm) {
            e.setCancelled(true);
            if (e.getClickedInventory() == e.getView().getTopInventory() && e.getWhoClicked() instanceof Player p) bm.click(e.getSlot(), p);
        } else if (h instanceof SpectateMenu sm) {
            e.setCancelled(true);
            if (e.getClickedInventory() == e.getView().getTopInventory() && e.getWhoClicked() instanceof Player p) sm.click(e.getSlot(), p);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (h instanceof BoardView.Holder || h instanceof ModeMenu || h instanceof SpectateMenu || h instanceof BotMenu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof BoardView.Holder h) h.view.onClosed();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        BoardView v = views.get(e.getPlayer().getUniqueId());
        if (v != null) v.dispose();
        invites.remove(e.getPlayer().getUniqueId());
        if (maps != null) maps.forget(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!views.containsKey(p.getUniqueId())) store.restore(p); // crash recovery
        Game g = active.get(p.getUniqueId());
        if (g != null)
            p.sendMessage(Component.text("You still have a match running. ", NamedTextColor.YELLOW)
                    .append(Component.text("[Open board]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/chessboard"))));
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && views.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (views.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    /** Taking damage closes the board first so the real inventory is back before any death drops. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && views.containsKey(p.getUniqueId())) closeView(p);
    }
}
