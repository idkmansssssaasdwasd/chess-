package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.function.Consumer;

/** Game-mode picker shown by /chessduel <player>. */
final class ModeMenu implements InventoryHolder {
    private final ChessDuelPlugin plugin;
    private final Consumer<TimeControl> onPick;
    private final Inventory inv;
    private final TimeControl[] modes = TimeControl.values();

    private ModeMenu(ChessDuelPlugin plugin, String title, Consumer<TimeControl> onPick) {
        this.plugin = plugin;
        this.onPick = onPick;
        this.inv = Bukkit.createInventory(this, 27, Component.text(title));
        for (int i = 0; i < 27; i++)
            inv.setItem(i, U.item(Material.BLACK_STAINED_GLASS_PANE, Component.text(" "), false));
        for (int i = 0; i < modes.length && i < 7; i++) {
            TimeControl m = modes[i];
            inv.setItem(10 + i, U.item(m.icon, U.bold(m.display, NamedTextColor.AQUA), m.chess960,
                    U.t(m.label(), NamedTextColor.WHITE),
                    U.t(m.chess960 ? "Shuffled start position" : "Standard chess", NamedTextColor.GRAY),
                    U.t("Click to choose", NamedTextColor.GREEN)));
        }
    }

    static void open(ChessDuelPlugin plugin, Player p, String title, Consumer<TimeControl> onPick) {
        p.openInventory(new ModeMenu(plugin, title, onPick).inv);
    }

    void click(int slot, Player p) {
        int i = slot - 10;
        if (i < 0 || i >= modes.length || i >= 7) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            onPick.accept(modes[i]);
        });
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }
}
