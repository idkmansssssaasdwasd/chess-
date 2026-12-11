package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checkmate cutscene, paced like a rivalry edit: title slam, cut to black, a face-off between the two
 * players' heads with caption cards, a heartbeat, strobe flashes on "BANG", then the winner is crowned
 * while the loser's head drops. Everything is per-viewer (only the audience sees the entities) and
 * needs no resource pack: it uses item/text display entities, titles, sounds and particles.
 */
final class CheckmateAnimation {
    private static final int BLACKOUT_AT = 30, SCENE_AT = 40, CAPTION1 = 46, CAPTION2 = 66,
            BANG_AT = 88, RESULT_AT = 96, RECAP_AT = 135, END_AT = 185;
    private static final float HEAD = 3.0f;

    private static final class Scene {
        ItemDisplay win, lose;
        TextDisplay winTag, loseTag, crown;
        Location winLoc, loseLoc;
    }

    private final ChessDuelPlugin plugin;
    private final Game game;
    private final int winnerSide;
    private final List<Player> audience = new ArrayList<>();
    private final Map<Player, Scene> scenes = new HashMap<>();
    private final List<Entity> entities = new ArrayList<>();
    private BukkitTask task;
    private int tick;
    private boolean done;

    private CheckmateAnimation(ChessDuelPlugin plugin, Game game, int winnerSide) {
        this.plugin = plugin;
        this.game = game;
        this.winnerSide = winnerSide;
    }

    static void start(ChessDuelPlugin plugin, Game game, int winnerSide) {
        CheckmateAnimation a = new CheckmateAnimation(plugin, game, winnerSide);
        for (int side : new int[]{1, -1}) {
            Player p = Bukkit.getPlayer(game.uuid(side));
            if (p != null && !a.audience.contains(p)) a.audience.add(p);
        }
        for (BoardView v : game.views) if (!a.audience.contains(v.player)) a.audience.add(v.player);
        if (a.audience.isEmpty()) return;
        plugin.animations.add(a);
        a.begin();
    }

    // ------------------------------------------------------------------ helpers

    private int roleOf(Player p) {
        return game.sideOf(p.getUniqueId());
    }

    private String winnerName() {
        return game.name(winnerSide);
    }

    private String loserName() {
        return game.name(-winnerSide);
    }

    private static Title title(Component main, Component sub, int in, int stay, int out) {
        return Title.title(main, sub, Title.Times.times(Duration.ofMillis(in * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(out * 50L)));
    }

    private static Component bold(String s, NamedTextColor c) {
        return Component.text(s, c, TextDecoration.BOLD);
    }

    /** Caption card in the style of the edit: white text, one highlighted word. */
    private static Component caption(String before, String hot, String after) {
        return Component.text(before, NamedTextColor.WHITE, TextDecoration.BOLD)
                .append(Component.text(hot, NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(after, NamedTextColor.WHITE, TextDecoration.BOLD));
    }

    private void blackout(Player p, int ticks) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false, false));
    }

    private ItemStack head(int side) {
        if (game.bot != null && side == game.botSide) return new ItemStack(Material.WITHER_SKELETON_SKULL);
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        it.editMeta(SkullMeta.class, m -> m.setOwningPlayer(Bukkit.getOfflinePlayer(game.uuid(side))));
        return it;
    }

    private static Transformation tf(float tx, float ty, float tz, float scale, float rollRad) {
        return new Transformation(new Vector3f(tx, ty, tz), new AxisAngle4f(rollRad, 0, 0, 1),
                new Vector3f(scale, scale, scale), new AxisAngle4f(0, 0, 0, 1));
    }

    private ItemDisplay spawnHead(Player viewer, Location loc, ItemStack item) {
        ItemDisplay d = loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setItemStack(item);
            e.setInterpolationDuration(10);
            e.setTransformation(tf(0, 0, 0, 0.01f, 0));
        });
        viewer.showEntity(plugin, d);
        entities.add(d);
        return d;
    }

    private TextDisplay spawnText(Player viewer, Location loc, Component text) {
        TextDisplay t = loc.getWorld().spawn(loc, TextDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.text(text);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBackgroundColor(Color.fromARGB(150, 0, 0, 0));
            e.setInterpolationDuration(10);
            e.setTransformation(tf(0, 0, 0, 0.01f, 0));
        });
        viewer.showEntity(plugin, t);
        entities.add(t);
        return t;
    }

    private void showAll(Title t) {
        for (Player p : audience) p.showTitle(t);
    }

    private void soundAll(Sound s, float vol, float pitch) {
        for (Player p : audience) p.playSound(p.getLocation(), s, vol, pitch);
    }

    // ------------------------------------------------------------------ timeline

    private void begin() {
        for (Player p : audience) {
            Component sub = Component.text(game.whiteName + "  vs  " + game.blackName, NamedTextColor.GRAY);
            p.showTitle(title(bold("\u265a CHECKMATE \u265a", NamedTextColor.DARK_RED), sub, 3, 24, 5));
            p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 1f, 0.5f);
            p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 0.7f);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1L, 1L);
    }

    private void step() {
        if (done) return;
        tick++;
        audience.removeIf(p -> !p.isOnline());
        if (audience.isEmpty() || tick >= END_AT) {
            finishNow();
            return;
        }
        if (tick == BLACKOUT_AT) stageBlackout();
        if (tick == SCENE_AT) stagePopIn();
        if (tick == CAPTION1) for (Player p : audience) p.sendActionBar(caption("Two kings. ", "One board.", ""));
        if (tick == CAPTION2) for (Player p : audience) p.sendActionBar(caption("Only one ", "walks away.", ""));
        if (tick > SCENE_AT && tick < BANG_AT) heartbeat();
        if (tick == BANG_AT - 2 || tick == BANG_AT + 2) for (Player p : audience) blackout(p, 2);   // strobe
        if (tick == BANG_AT) stageBang();
        if (tick == RESULT_AT) stageResult();
        if (tick > RESULT_AT && tick < RECAP_AT + 30) celebrate();
        if (tick == RECAP_AT) {
            Component recap = Component.text(winnerName(), NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text(" wins by checkmate on move " + game.pos.fullmove, NamedTextColor.WHITE));
            for (Player p : audience) p.sendActionBar(recap);
        }
    }

    private void stageBlackout() {
        for (Player p : new ArrayList<>(audience)) {
            plugin.closeView(p);                      // restores their real inventory first
            blackout(p, 14);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, END_AT, 10, false, false, false));
            p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, END_AT, 200, false, false, false));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 0.5f);
            buildScene(p);
        }
    }

    private void buildScene(Player p) {
        Location eye = p.getEyeLocation();
        double yaw = Math.toRadians(eye.getYaw());
        Vector dir = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
        Location center = eye.clone().add(dir.multiply(3.6)).add(0, -0.4, 0);
        Scene s = new Scene();
        s.winLoc = center.clone().add(right.clone().multiply(1.4));
        s.loseLoc = center.clone().add(right.clone().multiply(-1.4));
        for (Location l : new Location[]{s.winLoc, s.loseLoc}) {
            l.setYaw(eye.getYaw() + 180f);
            l.setPitch(0f);
        }
        scenes.put(p, s);
        s.win = spawnHead(p, s.winLoc, head(winnerSide));
        s.lose = spawnHead(p, s.loseLoc, head(-winnerSide));
        s.winTag = spawnText(p, s.winLoc.clone().add(0, 1.35, 0),
                bold("\u2654 WINNER", NamedTextColor.GOLD).append(Component.newline()).append(Component.text(winnerName(), NamedTextColor.WHITE)));
        s.loseTag = spawnText(p, s.loseLoc.clone().add(0, 1.35, 0),
                bold("\u265a LOSER", NamedTextColor.GRAY).append(Component.newline()).append(Component.text(loserName(), NamedTextColor.WHITE)));
        s.crown = spawnText(p, s.winLoc.clone().add(0, 2.15, 0), bold("\u2654", NamedTextColor.GOLD));
    }

    private void stagePopIn() {
        for (Player p : audience) {
            Scene s = scenes.get(p);
            if (s == null) continue;
            s.win.setInterpolationDelay(0);
            s.win.setTransformation(tf(0, 0, 0, HEAD, 0));
            s.lose.setInterpolationDelay(0);
            s.lose.setTransformation(tf(0, 0, 0, HEAD, 0));
            s.winTag.setInterpolationDelay(0);
            s.winTag.setTransformation(tf(0, 0, 0, 1.4f, 0));
            s.loseTag.setInterpolationDelay(0);
            s.loseTag.setTransformation(tf(0, 0, 0, 1.4f, 0));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.6f);
        }
    }

    private void heartbeat() {
        if (tick % 10 == 0) soundAll(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.9f, 0.55f);
        if (tick % 10 == 3) soundAll(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.6f, 0.45f);
        if (tick % 4 == 0) {
            for (Player p : audience) {
                Scene s = scenes.get(p);
                if (s == null) continue;
                p.spawnParticle(Particle.END_ROD, s.winLoc.clone().add(0, 0.3, 0), 2, 0.6, 0.6, 0.6, 0.01);
                p.spawnParticle(Particle.SMOKE, s.loseLoc.clone().add(0, 0.3, 0), 2, 0.6, 0.6, 0.6, 0.01);
            }
        }
    }

    private void stageBang() {
        soundAll(Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.2f);
        showAllBang();
        for (Player p : audience) {
            Scene s = scenes.get(p);
            if (s == null) continue;
            Location mid = s.winLoc.clone().add(s.loseLoc).multiply(0.5).add(0, 0.8, 0);
            p.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 1);
            p.spawnParticle(Particle.CRIT, mid, 40, 1.0, 0.8, 0.3, 0.3);
        }
    }

    private void showAllBang() {
        showAll(title(bold("BANG.", NamedTextColor.WHITE), Component.empty(), 0, 8, 4));
    }

    private void stageResult() {
        for (Player p : audience) {
            Scene s = scenes.get(p);
            int r = roleOf(p);
            if (r == winnerSide) {
                p.showTitle(title(bold("VICTORY", NamedTextColor.GOLD),
                        Component.text("You checkmated " + loserName(), NamedTextColor.YELLOW), 2, 60, 15));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            } else if (r == -winnerSide) {
                p.showTitle(title(bold("DEFEATED", NamedTextColor.DARK_RED),
                        Component.text(winnerName() + " checkmated you", NamedTextColor.GRAY), 2, 60, 15));
                p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.8f, 0.6f);
            } else {
                p.showTitle(title(bold("CHECKMATE", NamedTextColor.GOLD),
                        Component.text(winnerName() + " wins", NamedTextColor.YELLOW), 2, 60, 15));
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            }
            if (s == null) continue;
            // winner rises and is crowned
            s.win.setInterpolationDelay(0);
            s.win.setTransformation(tf(0, 0.35f, 0, HEAD * 1.25f, 0));
            s.winTag.setInterpolationDelay(0);
            s.winTag.setTransformation(tf(0, 0.5f, 0, 1.6f, 0));
            s.crown.setInterpolationDelay(0);
            s.crown.setTransformation(tf(0, 0.5f, 0, 6f, 0));
            // loser tips over and drops "into the ground"
            s.lose.setInterpolationDuration(14);
            s.lose.setInterpolationDelay(0);
            s.lose.setTransformation(tf(-0.2f, -1.7f, 0, HEAD * 0.9f, 1.25f));
            s.loseTag.setInterpolationDuration(14);
            s.loseTag.setInterpolationDelay(0);
            s.loseTag.setTransformation(tf(0, -2.1f, 0, 1.1f, 0));
            p.spawnParticle(Particle.TOTEM_OF_UNDYING, s.winLoc.clone().add(0, 1.0, 0), 60, 0.7, 0.7, 0.7, 0.4);
            p.spawnParticle(Particle.SOUL_FIRE_FLAME, s.loseLoc.clone().add(0, 0.2, 0), 25, 0.5, 0.3, 0.5, 0.05);
        }
        soundAll(Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.7f, 1f);
    }

    private void celebrate() {
        if (tick % 8 == 0) {
            for (Player p : audience) {
                Scene s = scenes.get(p);
                if (s == null) continue;
                p.spawnParticle(Particle.FIREWORK, s.winLoc.clone().add(0, 1.6, 0), 12, 0.8, 0.5, 0.8, 0.08);
                p.spawnParticle(Particle.SMOKE, s.loseLoc.clone().add(0, -0.8, 0), 6, 0.5, 0.2, 0.5, 0.01);
            }
        }
        if (tick % 24 == 0) soundAll(Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 0.8f, 1f);
    }

    // ------------------------------------------------------------------ cleanup

    void finishNow() {
        if (done) return;
        done = true;
        if (task != null) task.cancel();
        for (Entity e : entities) if (e.isValid()) e.remove();
        entities.clear();
        for (Player p : audience) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
        plugin.animations.remove(this);
    }
}
