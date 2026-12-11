package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.ArrayList;
import java.util.List;

/** Bot picker for /chessmatch. */
final class BotMenu implements InventoryHolder {
    private final ChessDuelPlugin plugin;
    private final List<BotProfile> bots;
    private final List<Integer> slots = new ArrayList<>();
    private final Inventory inv;

    private BotMenu(ChessDuelPlugin plugin) {
        this.plugin = plugin;
        this.bots = plugin.bots();
        this.inv = Bukkit.createInventory(this, 36, Component.text("\u265f Play against a bot"));
        for (int i = 0; i < 36; i++)
            inv.setItem(i, U.item(Material.BLACK_STAINED_GLASS_PANE, Component.text(" "), false));
        for (int r = 1; r <= 2; r++) for (int c = 1; c <= 7; c++) slots.add(r * 9 + c);
        for (int i = 0; i < bots.size() && i < slots.size(); i++) {
            BotProfile b = bots.get(i);
            inv.setItem(slots.get(i), U.item(b.icon(), U.bold(b.name(), NamedTextColor.GOLD), false,
                    U.t("Strength: ~" + b.rating(), NamedTextColor.AQUA),
                    U.t(b.description(), NamedTextColor.GRAY),
                    U.t("Click to challenge", NamedTextColor.GREEN)));
        }
    }

    static void open(ChessDuelPlugin plugin, Player p) {
        p.openInventory(new BotMenu(plugin).inv);
    }

    void click(int slot, Player p) {
        int i = slots.indexOf(slot);
        if (i < 0 || i >= bots.size()) return;
        BotProfile b = bots.get(i);
        Bukkit.getScheduler().runTask(plugin, () -> plugin.pickBotMode(p, b));
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }
}
