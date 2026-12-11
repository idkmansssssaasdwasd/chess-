package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Lists ongoing matches for /spectatechessmatch. */
final class SpectateMenu implements InventoryHolder {
    private final ChessDuelPlugin plugin;
    private final List<Game> list;
    private final Inventory inv;

    private SpectateMenu(ChessDuelPlugin plugin, List<Game> list) {
        this.plugin = plugin;
        this.list = list;
        int rows = Math.max(1, Math.min(6, (list.size() + 8) / 9));
        this.inv = Bukkit.createInventory(this, rows * 9, Component.text("\u265f Ongoing chess matches"));
        for (int i = 0; i < list.size() && i < 54; i++) {
            Game g = list.get(i);
            ItemStack it = new ItemStack(Material.PLAYER_HEAD);
            it.editMeta(SkullMeta.class, m -> {
                m.setOwningPlayer(Bukkit.getOfflinePlayer(g.white));
                m.displayName(U.bold(g.whiteName + " vs " + g.blackName, NamedTextColor.WHITE));
                m.lore(List.of(
                        U.t(g.tc.display + " " + g.tc.label(), NamedTextColor.AQUA),
                        U.t("Move " + g.pos.fullmove + (g.pos.white ? " \u2022 White to move" : " \u2022 Black to move"), NamedTextColor.GRAY),
                        U.t("Spectators: " + spectators(g), NamedTextColor.DARK_GRAY),
                        U.t("Click to spectate", NamedTextColor.GREEN)));
            });
            inv.setItem(i, it);
        }
    }

    private static int spectators(Game g) {
        int n = 0;
        for (BoardView v : g.views) if (v.spectator) n++;
        return n;
    }

    static void open(ChessDuelPlugin plugin, Player p) {
        List<Game> l = new ArrayList<>(plugin.games);
        l.removeIf(g -> g.over);
        if (l.isEmpty()) {
            p.sendMessage(Component.text("No chess matches are being played right now.", NamedTextColor.GRAY));
            return;
        }
        p.openInventory(new SpectateMenu(plugin, l).inv);
    }

    void click(int slot, Player p) {
        if (slot < 0 || slot >= list.size() || slot >= 54) return;
        Game g = list.get(slot);
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            if (g.over) {
                p.sendMessage(Component.text("That match has already ended.", NamedTextColor.RED));
                return;
            }
            BoardView.open(plugin, p, g, true);
        });
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }
}
