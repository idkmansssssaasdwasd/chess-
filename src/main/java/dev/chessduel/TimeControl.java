package dev.chessduel;

import org.bukkit.Material;

enum TimeControl {
    BULLET("Bullet", 60, 0, false, Material.SPECTRAL_ARROW),
    BLITZ("Blitz", 180, 2, false, Material.LIGHTNING_ROD),
    RAPID("Rapid", 600, 0, false, Material.CLOCK),
    CLASSICAL("Classical", 1800, 0, false, Material.BOOK),
    CHESS960("Chess960", 600, 0, true, Material.ENDER_EYE),
    BLITZ960("Blitz960", 180, 2, true, Material.NETHER_STAR),
    UNLIMITED("Casual", 0, 0, false, Material.SNOWBALL);

    final String display;
    final int seconds, increment;
    final boolean chess960;
    final Material icon;

    TimeControl(String display, int seconds, int increment, boolean chess960, Material icon) {
        this.display = display;
        this.seconds = seconds;
        this.increment = increment;
        this.chess960 = chess960;
        this.icon = icon;
    }

    boolean timed() {
        return seconds > 0;
    }

    String label() {
        return timed() ? (seconds / 60) + "|" + increment : "no clock";
    }

    static TimeControl parse(String s) {
        String k = s.toUpperCase().replace("-", "").replace("_", "").replace(" ", "");
        if (k.equals("960") || k.equals("FISCHER")) return CHESS960;
        if (k.equals("CASUAL") || k.equals("NOCLOCK")) return UNLIMITED;
        for (TimeControl t : values()) if (t.name().equals(k)) return t;
        return null;
    }
}
