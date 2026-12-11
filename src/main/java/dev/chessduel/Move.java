package dev.chessduel;

/** A chess move. For castling, {@code to} is the king's destination and {@code rookFrom} the rook's square. */
record Move(int from, int to, int promo, boolean castle, int rookFrom, boolean ep) {

    static Move normal(int from, int to) {
        return new Move(from, to, 0, false, -1, false);
    }

    static String sq(int s) {
        return "" + (char) ('a' + s % 8) + (s / 8 + 1);
    }

    String label() {
        if (castle) return to % 8 == 6 ? "O-O" : "O-O-O";
        String p = promo == 0 ? "" : "=" + "?PNBRQK".charAt(promo);
        return sq(from) + " \u2192 " + sq(to) + p;
    }
}
