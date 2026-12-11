package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

final class Game {
    private static int counter = 1;

    final int id = counter++;
    final ChessDuelPlugin plugin;
    final UUID white, black;
    final String whiteName, blackName;
    final TimeControl tc;
    final List<BoardView> views = new ArrayList<>();

    Position pos;
    List<Move> legal;
    Move last;
    int plies;
    boolean over;
    String resultText = "";
    /** 0 none, 1 white offered, -1 black offered. */
    int drawOfferBy;
    BotProfile bot;
    int botSide;
    private boolean botThinking;

    private final long[] ms = new long[2];
    private long turnStart;
    private final Map<String, Integer> seen = new HashMap<>();
    private final long[] offlineSince = new long[2];

    Game(ChessDuelPlugin plugin, UUID white, String whiteName, UUID black, String blackName, TimeControl tc) {
        this.plugin = plugin;
        this.white = white;
        this.black = black;
        this.whiteName = whiteName;
        this.blackName = blackName;
        this.tc = tc;
        this.pos = tc.chess960 ? Position.chess960(new Random()) : Position.standard();
        this.legal = pos.legalMoves();
        this.ms[0] = this.ms[1] = tc.seconds * 1000L;
        this.turnStart = System.currentTimeMillis();
        seen.put(pos.key(), 1);
    }

    int sideOf(UUID id) {
        return id.equals(white) ? 1 : id.equals(black) ? -1 : 0;
    }

    boolean isTurn(int side) {
        return side != 0 && pos.white == (side == 1);
    }

    UUID uuid(int side) {
        return side == 1 ? white : black;
    }

    String name(int side) {
        return side == 1 ? whiteName : blackName;
    }

    boolean clockRunning() {
        return tc.timed() && plies >= 2 && !over;
    }

    long remaining(int side) {
        int i = side == 1 ? 0 : 1;
        long r = ms[i];
        if (clockRunning() && pos.white == (side == 1)) r -= System.currentTimeMillis() - turnStart;
        return Math.max(0, r);
    }

    String clockText(int side) {
        return tc.timed() ? U.clock(remaining(side)) : "\u221e";
    }

    // ------------------------------------------------------------------ actions

    void play(UUID who, Move m) {
        if (over) return;
        int side = sideOf(who);
        if (side == 0 || !isTurn(side) || !legal.contains(m)) return;
        long now = System.currentTimeMillis();
        int idx = side == 1 ? 0 : 1;
        if (clockRunning()) {
            ms[idx] -= now - turnStart;
            if (ms[idx] <= 0) {
                ms[idx] = 0;
                end(-side, "timeout");
                return;
            }
            ms[idx] += tc.increment * 1000L;
        }
        turnStart = now;
        boolean capture = !m.castle() && (pos.b[m.to()] != 0 || m.ep());
        pos = pos.apply(m);
        plies++;
        last = m;
        drawOfferBy = 0;
        legal = pos.legalMoves();
        int count = seen.merge(pos.key(), 1, Integer::sum);
        boolean check = pos.inCheck();

        Sound s = check ? Sound.BLOCK_NOTE_BLOCK_PLING : capture ? Sound.BLOCK_WOOD_BREAK : Sound.BLOCK_WOOD_PLACE;
        for (BoardView v : views) v.player.playSound(v.player.getLocation(), s, 1f, 1f);

        if (legal.isEmpty()) {
            if (check) end(side, "checkmate");
            else end(0, "stalemate");
        } else if (count >= 3) end(0, "threefold repetition");
        else if (pos.halfmove >= 100) end(0, "the fifty-move rule");
        else if (pos.insufficient()) end(0, "insufficient material");
        else {
            refreshAll();
            maybeBotMove();
        }
    }

    void maybeBotMove() {
        if (over || bot == null || botThinking || !isTurn(botSide)) return;
        botThinking = true;
        final Position snap = pos;
        final int expected = plies;
        final BotProfile b = bot;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Move m;
            try {
                m = BotEngine.choose(snap, b);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Bot search failed: " + ex);
                m = null;
            }
            final Move chosen = m;
            long delay = 12 + new Random().nextInt(25);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                botThinking = false;
                if (over || plies != expected) return;
                if (chosen != null) play(uuid(botSide), chosen);
            }, delay);
        });
    }

    void resign(UUID who) {
        int side = sideOf(who);
        if (!over && side != 0) end(-side, "resignation");
    }

    void drawAction(UUID who) {
        int side = sideOf(who);
        if (over || side == 0) return;
        if (bot != null && side == -botSide) {
            if (BotEngine.evaluate(pos, botSide) <= 50) end(0, "agreement");
            else {
                Player h = Bukkit.getPlayer(who);
                if (h != null) h.sendMessage(Component.text(bot.name() + " declined your draw offer.", NamedTextColor.GRAY));
            }
            return;
        }
        if (drawOfferBy == 0) {
            drawOfferBy = side;
            Player o = Bukkit.getPlayer(uuid(-side));
            if (o != null)
                o.sendMessage(Component.text(name(side) + " offered a draw. Open your board (/chessboard) to accept.", NamedTextColor.YELLOW));
            refreshAll();
        } else if (drawOfferBy == side) {
            drawOfferBy = 0;
            refreshAll();
        } else end(0, "agreement");
    }

    void end(int winner, String reason) {
        if (over) return;
        over = true;
        drawOfferBy = 0;
        String who = winner == 1 ? whiteName + " (White) wins" : winner == -1 ? blackName + " (Black) wins" : "Draw";
        resultText = who + " by " + reason;
        if (winner == 0) resultText = "Draw \u2013 " + reason;
        if (bot == null) plugin.stats().record(white, black, winner);
        else if (plugin.getConfig().getBoolean("count-bot-games-in-rankings", true)) {
            int human = -botSide;
            plugin.stats().recordSolo(uuid(human), winner == 0 ? 0 : (winner == human ? 1 : -1));
        }
        plugin.finish(this);
        Component msg = Component.text("\u265f " + whiteName + " vs " + blackName + ": " + resultText, NamedTextColor.GOLD);
        broadcastResult(msg, Sound.ENTITY_PLAYER_LEVELUP);
        refreshAll();
        if ("checkmate".equals(reason) && plugin.getConfig().getBoolean("checkmate-animation", true))
            CheckmateAnimation.start(plugin, this, winner);
    }

    private void abort() {
        if (over) return;
        over = true;
        resultText = "Match aborted (no first move was played in time)";
        plugin.finish(this);
        broadcastResult(Component.text("\u265f " + resultText, NamedTextColor.GRAY), Sound.BLOCK_NOTE_BLOCK_BASS);
        refreshAll();
    }

    private void broadcastResult(Component msg, Sound sound) {
        List<Player> targets = new ArrayList<>();
        for (int side : new int[]{1, -1}) {
            Player p = Bukkit.getPlayer(uuid(side));
            if (p != null) targets.add(p);
        }
        for (BoardView v : views) if (!targets.contains(v.player)) targets.add(v.player);
        for (Player p : targets) {
            p.sendMessage(msg);
            p.playSound(p.getLocation(), sound, 1f, 1f);
        }
    }

    // ------------------------------------------------------------------ ticking / views

    void tick() {
        if (over) return;
        long now = System.currentTimeMillis();
        for (int i = 0; i < 2; i++) {
            if (bot != null && (i == 0 ? 1 : -1) == botSide) continue;
            Player p = Bukkit.getPlayer(i == 0 ? white : black);
            if (p == null) {
                if (offlineSince[i] == 0) offlineSince[i] = now;
                else if (now - offlineSince[i] > plugin.disconnectForfeitMs()) {
                    end(i == 0 ? -1 : 1, "abandonment");
                    return;
                }
            } else offlineSince[i] = 0;
        }
        if (plies < 2) {
            if (now - turnStart > plugin.firstMoveTimeoutMs()) abort();
            return;
        }
        if (clockRunning()) {
            int side = pos.white ? 1 : -1;
            if (remaining(side) <= 0) {
                end(-side, "timeout");
                return;
            }
        }
        for (BoardView v : new ArrayList<>(views)) v.renderSide();
    }

    void refreshAll() {
        for (BoardView v : new ArrayList<>(views)) {
            v.clearSelection();
            v.render();
        }
    }
}
