package dev.chessduel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;

final class U {
    private U() {
    }

    static Component t(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    static Component bold(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true);
    }

    static ItemStack item(Material m, Component name, boolean glint, Component... lore) {
        ItemStack it = new ItemStack(m);
        it.editMeta(meta -> {
            meta.displayName(name);
            if (lore.length > 0) meta.lore(Arrays.asList(lore));
            if (glint) meta.setEnchantmentGlintOverride(true);
        });
        return it;
    }

    /** Item whose stack count is used as a visible number (max stack raised so any piece/clock can carry it). */
    static ItemStack counted(Material m, int amount, Component name, boolean glint, Component... lore) {
        ItemStack it = item(m, name, glint, lore);
        it.editMeta(meta -> meta.setMaxStackSize(99));
        it.setAmount(Math.max(1, Math.min(99, amount)));
        return it;
    }

    static String clock(long ms) {
        if (ms < 0) ms = 0;
        if (ms < 10_000) return String.format("%.1f", ms / 1000.0);
        long s = (ms + 999) / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
