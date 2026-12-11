package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A chess board drawn across 8 inventory rows: 4 rows of a custom chest (top) + the player's own
 * 4 inventory rows (bottom). Column 9 of every row is the side panel (clocks, draw, resign...).
 */
final class BoardView {
    static final class Holder implements InventoryHolder {
        final BoardView view;

        Holder(BoardView view) {
            this.view = view;
        }

        @Override
        public Inventory getInventory() {
            return view.top;
        }
    }

    private static final String[] NAMES = {"", "Pawn", "Knight", "Bishop", "Rook", "Queen", "King"};
    private static final String[] W_GLYPH = {"", "\u2659", "\u2658", "\u2657", "\u2656", "\u2655", "\u2654"};
    private static final String[] B_GLYPH = {"", "\u265f", "\u265e", "\u265d", "\u265c", "\u265b", "\u265a"};
    private static final String[] MAT = {"", "CANDLE", "BANNER", "BED", "CONCRETE", "SHULKER_BOX", "GLAZED_TERRACOTTA"};

    final ChessDuelPlugin plugin;
    final Player player;
    final Game game;
    final boolean spectator;
    final boolean whiteBottom;
    final Inventory top;

    private boolean disposed;
    private int selected = -1;
    private List<Move> selMoves = List.of();
    private List<Move> promo;
    private long resignArmed;

    private BoardView(ChessDuelPlugin plugin, Player player, Game game, boolean spectator) {
        this.plugin = plugin;
        this.player = player;
        this.game = game;
        this.spectator = spectator;
        this.whiteBottom = spectator || game.sideOf(player.getUniqueId()) == 1;
        this.top = Bukkit.createInventory(new Holder(this), 36, Component.text(fileRuler()));
    }

    /** File letters drawn in the window title, spaced to sit over the 9 slot columns (default font metrics). */
    private String fileRuler() {
        StringBuilder sb = new StringBuilder(" ");
        for (int c = 0; c < 8; c++) sb.append((char) ('a' + (whiteBottom ? c : 7 - c))).append("   ");
        return sb.toString();
    }

    static BoardView open(ChessDuelPlugin plugin, Player p, Game g, boolean spectator) {
        plugin.closeView(p);
        BoardView v = new BoardView(plugin, p, g, spectator);
        plugin.inv().stash(p);
        plugin.views.put(p.getUniqueId(), v);
        g.views.add(v);
        Runnable show = () -> {
            p.openInventory(v.top);
            v.render();
        };
        if (plugin.maps() == null) show.run();
        else plugin.maps().prime(p, () -> !v.disposed && plugin.views.get(p.getUniqueId()) == v, show);
        return v;
    }

    // ------------------------------------------------------------------ lifecycle

    void dispose() {
        if (disposed) return;
        disposed = true;
        game.views.remove(this);
        plugin.views.remove(player.getUniqueId(), this);
        plugin.inv().restore(player);
    }

    /** Called from the inventory-close event. */
    void onClosed() {
        if (disposed) return;
        dispose();
        if (!spectator && !game.over) {
            player.sendMessage(Component.text("Board closed \u2013 your match is still running! ", NamedTextColor.YELLOW)
                    .append(Component.text("[Reopen board]", NamedTextColor.GREEN)
                            .clickEvent(ClickEvent.runCommand("/chessboard"))));
        }
    }

    void clearSelection() {
        selected = -1;
        selMoves = List.of();
        promo = null;
    }

    // ------------------------------------------------------------------ geometry

    private int sqAt(int dr, int col) {
        return whiteBottom ? (7 - dr) * 8 + col : dr * 8 + (7 - col);
    }

    private void setDisplay(int dr, int col, ItemStack it) {
        if (dr < 4) top.setItem(dr * 9 + col, it);
        else player.getInventory().setItem(dr < 7 ? 9 + (dr - 4) * 9 + col : col, it);
    }

    private static boolean hits(Move m, int sq) {
        return (m.to() == sq && m.to() != m.from()) || (m.castle() && m.rookFrom() == sq);
    }

    // ------------------------------------------------------------------ rendering

    void render() {
        if (disposed) return;
        for (int dr = 0; dr < 8; dr++)
            for (int col = 0; col < 8; col++) {
                int sq = sqAt(dr, col);
                ItemStack it = squareItem(sq);
                int rank = sq / 8 + 1;
                if (col == 0 && rank >= 2) {   // rank number shows as the stack count (1 shows nothing)
                    it.editMeta(m -> m.setMaxStackSize(99));
                    it.setAmount(rank);
                }
                setDisplay(dr, col, it);
            }
        renderSide();
    }

    /** Square drawn as a map item (real piece artwork); returns null when maps aren't available. */
    private ItemStack mapSquare(int sq) {
        PieceMaps maps = plugin.maps();
        if (maps == null || !maps.ready()) return null;
        Position pos = game.pos;
        int pc = pos.b[sq];
        int r = sq / 8, f = sq % 8;
        String ld = (r + f) % 2 == 0 ? "d" : "l";
        boolean target = false;
        for (Move m : selMoves) if (hits(m, sq)) target = true;
        boolean inCheck = pc != 0 && Math.abs(pc) == Position.K && (pc > 0) == pos.white && pos.inCheck();
        boolean lastHere = game.last != null && (sq == game.last.from() || sq == game.last.to());
        String bg = inCheck ? "c" + ld : lastHere ? "l" + ld : ld;
        String piece = pc == 0 ? "x" : (pc > 0 ? "w" : "b") + "pnbrqk".charAt(Math.abs(pc) - 1);
        ItemStack it = maps.item(bg, piece, pc == 0 && target ? "dot" : "-");
        if (it == null) return null;
        String coord = Move.sq(sq);
        List<Component> lore = new ArrayList<>();
        Component name;
        boolean glint = false;
        if (pc == 0) {
            name = U.t(coord, target ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.GRAY);
            if (target) lore.add(U.t("Move here", NamedTextColor.GRAY));
        } else {
            int t = Math.abs(pc);
            boolean mine = pc * (pos.white ? 1 : -1) > 0;
            name = U.bold((pc > 0 ? "White " : "Black ") + NAMES[t] + "  " + coord, pc > 0 ? NamedTextColor.WHITE : NamedTextColor.GRAY);
            if (sq == selected) {
                glint = true;
                lore.add(U.t("Selected", NamedTextColor.GREEN));
            }
            if (target) {
                glint = true;
                lore.add(U.t(mine ? "Castle" : "Capture", NamedTextColor.LIGHT_PURPLE));
            }
            if (inCheck) lore.add(U.t("In check!", NamedTextColor.RED));
        }
        final Component fname = name;
        final boolean fglint = glint;
        it.editMeta(m -> {
            m.displayName(fname);
            if (!lore.isEmpty()) m.lore(lore);
            if (fglint) m.setEnchantmentGlintOverride(true);
        });
        return it;
    }

    private ItemStack squareItem(int sq) {
        ItemStack viaMap = mapSquare(sq);
        if (viaMap != null) return viaMap;
        Position pos = game.pos;
        int pc = pos.b[sq];
        int r = sq / 8, f = sq % 8;
        boolean dark = (r + f) % 2 == 0;
        String coord = Move.sq(sq);

        boolean target = false;
        for (Move m : selMoves) if (hits(m, sq)) target = true;

        if (pc == 0) {
            if (target)
                return U.item(plugin.hintMat, U.t(coord, NamedTextColor.LIGHT_PURPLE), false, U.t("Move here", NamedTextColor.GRAY));
            if (game.last != null && sq == game.last.from())
                return U.item(plugin.lastMat, U.t(coord, NamedTextColor.GOLD), false, U.t("Last move", NamedTextColor.GRAY));
            return U.item(dark ? plugin.darkMat : plugin.lightMat, U.t(coord, NamedTextColor.GRAY), false);
        }

        boolean selectedHere = sq == selected;
        boolean inCheck = Math.abs(pc) == Position.K && (pc > 0) == pos.white && pos.inCheck();
        List<Component> lore = new ArrayList<>();
        lore.add(U.t(coord, NamedTextColor.DARK_GRAY));
        if (selectedHere) lore.add(U.t("Selected", NamedTextColor.GREEN));
        if (target) lore.add(U.t(pc * (pos.white ? 1 : -1) > 0 ? "Castle" : "Capture", NamedTextColor.LIGHT_PURPLE));
        if (inCheck) lore.add(U.t("In check!", NamedTextColor.RED));
        if (game.last != null && sq == game.last.to()) lore.add(U.t("Last move", NamedTextColor.GOLD));
        return pieceItem(pc, selectedHere || target || inCheck, inCheck, lore);
    }

    private ItemStack pieceItem(int pc, boolean glint, boolean red, List<Component> lore) {
        int t = Math.abs(pc);
        boolean w = pc > 0;
        Material m = Material.valueOf((w ? "WHITE_" : "BLACK_") + MAT[t]);
        TextColor c = red ? NamedTextColor.RED : w ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY;
        Component name = U.bold((w ? W_GLYPH[t] : B_GLYPH[t]) + " " + (w ? "White " : "Black ") + NAMES[t], c);
        return U.item(m, name, glint, lore.toArray(new Component[0]));
    }

    void renderSide() {
        if (disposed) return;
        int topSide = whiteBottom ? -1 : 1;
        int botSide = -topSide;
        setDisplay(0, 8, clockTile(topSide, true));
        setDisplay(1, 8, clockTile(topSide, false));
        setDisplay(6, 8, clockTile(botSide, true));
        setDisplay(7, 8, clockTile(botSide, false));
        if (promo != null) {
            int mover = game.pos.white ? 1 : -1;
            int[] types = {Position.Q, Position.R, Position.B, Position.N};
            for (int i = 0; i < 4; i++) {
                List<Component> lore = List.of(U.t("Click to promote", NamedTextColor.GREEN));
                setDisplay(2 + i, 8, pieceItem(types[i] * mover, true, false, lore));
            }
        } else {
            setDisplay(2, 8, statusItem());
            setDisplay(3, 8, drawItem());
            setDisplay(4, 8, resignItem());
            setDisplay(5, 8, U.item(Material.BARRIER,
                    U.bold(spectator ? "Stop spectating" : "Close board", NamedTextColor.RED), false,
                    U.t(spectator ? "Leave this match" : "Your match keeps running", NamedTextColor.GRAY),
                    U.t(spectator ? "" : "Reopen with /chessboard", NamedTextColor.GRAY)));
        }
    }

    /** Two stacked tiles per player: minutes (clock) on top, seconds (torch) below; the count is the number. */
    private ItemStack clockTile(int side, boolean minutesTile) {
        boolean toMove = !game.over && game.pos.white == (side == 1);
        long rem = game.remaining(side);
        TextColor cc = !game.tc.timed() ? NamedTextColor.GRAY
                : rem < 20_000 && toMove ? NamedTextColor.RED : toMove ? NamedTextColor.GREEN : NamedTextColor.GRAY;
        Component name = U.bold(game.name(side), NamedTextColor.WHITE)
                .append(U.t("   \u23f1 " + game.clockText(side), cc));
        Component sub = U.t(side == 1 ? "White" : "Black", NamedTextColor.DARK_GRAY);
        if (!game.tc.timed()) {
            if (!minutesTile) return filler();
            return U.item(Material.ENDER_EYE, name, toMove, sub, U.t("No clock \u221e", NamedTextColor.GRAY));
        }
        long s = (rem + 999) / 1000;
        int v = minutesTile ? (int) Math.min(99, s / 60) : (int) (s % 60);
        Component unit = U.t(v + (minutesTile ? " min" : " sec"), cc);
        if (v == 0)
            return U.item(Material.GRAY_STAINED_GLASS_PANE, name, false, sub, U.t("0" + (minutesTile ? " min" : " sec"), NamedTextColor.GRAY));
        Material m = minutesTile ? Material.CLOCK : Material.REDSTONE_TORCH;
        return U.counted(m, v, name, toMove, sub, unit);
    }

    private ItemStack filler() {
        return U.item(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "), false);
    }

    private ItemStack statusItem() {
        if (game.over) return U.item(Material.WRITTEN_BOOK, U.bold("Match over", NamedTextColor.GOLD), true,
                U.t(game.resultText, NamedTextColor.YELLOW));
        int mover = game.pos.white ? 1 : -1;
        int mine = spectator ? 0 : game.sideOf(player.getUniqueId());
        Component head;
        if (spectator) head = U.bold((mover == 1 ? "White" : "Black") + " to move", NamedTextColor.WHITE);
        else if (mine == mover) head = U.bold("Your turn", NamedTextColor.GREEN);
        else head = U.bold("Opponent's turn", NamedTextColor.GRAY);
        List<Component> lore = new ArrayList<>();
        if (game.pos.inCheck()) lore.add(U.bold("Check!", NamedTextColor.RED));
        lore.add(U.t(game.last == null ? "No moves yet" : "Last: " + game.last.label(), NamedTextColor.GRAY));
        lore.add(U.t("Move " + game.pos.fullmove + " \u2022 " + game.tc.display + " " + game.tc.label(), NamedTextColor.DARK_GRAY));
        if (game.plies < 2 && game.tc.timed()) lore.add(U.t("Clock starts after each side's first move", NamedTextColor.DARK_GRAY));
        return U.item(Material.PAPER, head, false, lore.toArray(new Component[0]));
    }

    private ItemStack drawItem() {
        if (spectator || game.over) return filler();
        int mine = game.sideOf(player.getUniqueId());
        if (game.drawOfferBy == 0)
            return U.item(Material.YELLOW_CONCRETE, U.bold("Offer draw", NamedTextColor.YELLOW), false);
        if (game.drawOfferBy == mine)
            return U.item(Material.YELLOW_CONCRETE, U.bold("Cancel draw offer", NamedTextColor.YELLOW), true);
        return U.item(Material.LIME_CONCRETE, U.bold("Accept draw", NamedTextColor.GREEN), true,
                U.t("Your opponent offered a draw", NamedTextColor.GRAY));
    }

    private ItemStack resignItem() {
        if (spectator || game.over) return filler();
        boolean armed = System.currentTimeMillis() - resignArmed < 5000;
        return U.item(Material.RED_CONCRETE, U.bold(armed ? "Click again to resign" : "Resign", NamedTextColor.RED), armed);
    }

    // ------------------------------------------------------------------ input

    void click(int dr, int col) {
        if (disposed) return;
        if (col == 8) {
            control(dr);
            return;
        }
        if (spectator || game.over) return;
        if (promo != null) {
            clearSelection();
            render();
            return;
        }
        int side = game.sideOf(player.getUniqueId());
        if (!game.isTurn(side)) {
            player.sendActionBar(Component.text("It's not your turn", NamedTextColor.RED));
            return;
        }
        int sq = sqAt(dr, col);
        int pc = game.pos.b[sq];
        if (selected != -1) {
            List<Move> matches = new ArrayList<>();
            for (Move m : selMoves) if (hits(m, sq)) matches.add(m);
            if (!matches.isEmpty()) {
                if (matches.size() > 1 && matches.get(0).promo() != 0) {
                    promo = matches;
                    renderSide();
                    return;
                }
                Move m = matches.get(0);
                clearSelection();
                game.play(player.getUniqueId(), m);
                return;
            }
        }
        if (pc * side > 0 && sq != selected) {
            selected = sq;
            player.sendActionBar(Component.text("Selected " + Move.sq(sq) + " \u2022 " + NAMES[Math.abs(pc)], NamedTextColor.LIGHT_PURPLE));
            List<Move> mv = new ArrayList<>();
            for (Move m : game.legal) if (m.from() == sq) mv.add(m);
            selMoves = mv;
        } else clearSelection();
        render();
    }

    private void control(int dr) {
        if (promo != null && dr >= 2 && dr <= 5) {
            int type = new int[]{Position.Q, Position.R, Position.B, Position.N}[dr - 2];
            for (Move m : promo) {
                if (m.promo() == type) {
                    clearSelection();
                    game.play(player.getUniqueId(), m);
                    return;
                }
            }
            return;
        }
        switch (dr) {
            case 3 -> {
                if (!spectator && !game.over) game.drawAction(player.getUniqueId());
            }
            case 4 -> {
                if (spectator || game.over) return;
                long now = System.currentTimeMillis();
                if (now - resignArmed < 5000) {
                    resignArmed = 0;
                    game.resign(player.getUniqueId());
                } else {
                    resignArmed = now;
                    renderSide();
                }
            }
            case 5 -> Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
            default -> {
            }
        }
    }
}
