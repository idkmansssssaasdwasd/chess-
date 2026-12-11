package dev.chessduel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Full chess rules (castling incl. Chess960, en passant, promotion, draw detection helpers).
 * Squares are 0..63 with a1 = 0, h1 = 7, a8 = 56. White pieces are positive, black negative.
 */
final class Position {
    static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;

    private static final int[][] KN = {{1, 2}, {2, 1}, {-1, 2}, {-2, 1}, {1, -2}, {2, -1}, {-1, -2}, {-2, -1}};
    private static final int[][] ORTH = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAG = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] KING = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    final int[] b = new int[64];
    boolean white = true;
    int ep = -1;
    /** Castling rook files: [white queenside, white kingside, black queenside, black kingside], -1 = lost. */
    final int[] rook = {-1, -1, -1, -1};
    int halfmove = 0, fullmove = 1;

    Position copy() {
        Position n = new Position();
        System.arraycopy(b, 0, n.b, 0, 64);
        n.white = white;
        n.ep = ep;
        System.arraycopy(rook, 0, n.rook, 0, 4);
        n.halfmove = halfmove;
        n.fullmove = fullmove;
        return n;
    }

    // ------------------------------------------------------------------ setup

    static Position standard() {
        return fromBackRank(new int[]{R, N, B, Q, K, B, N, R});
    }

    static Position chess960(Random r) {
        int[] back = new int[8];
        List<Integer> free = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 7));
        int b1 = new int[]{0, 2, 4, 6}[r.nextInt(4)];
        int b2 = new int[]{1, 3, 5, 7}[r.nextInt(4)];
        back[b1] = B;
        back[b2] = B;
        free.remove(Integer.valueOf(b1));
        free.remove(Integer.valueOf(b2));
        back[free.remove(r.nextInt(free.size()))] = Q;
        back[free.remove(r.nextInt(free.size()))] = N;
        back[free.remove(r.nextInt(free.size()))] = N;
        Collections.sort(free);
        back[free.get(0)] = R;
        back[free.get(1)] = K;
        back[free.get(2)] = R;
        return fromBackRank(back);
    }

    static Position fromBackRank(int[] back) {
        Position p = new Position();
        int kf = 0;
        for (int f = 0; f < 8; f++) {
            p.b[f] = back[f];
            p.b[8 + f] = P;
            p.b[48 + f] = -P;
            p.b[56 + f] = -back[f];
            if (back[f] == K) kf = f;
        }
        for (int f = 0; f < 8; f++) {
            if (back[f] != R) continue;
            int s = f < kf ? 0 : 1;
            p.rook[s] = f;
            p.rook[2 + s] = f;
        }
        return p;
    }

    // ------------------------------------------------------------------ queries

    int kingSq(int side) {
        for (int i = 0; i < 64; i++) if (b[i] == side * K) return i;
        return -1;
    }

    boolean inCheck(int side) {
        int k = kingSq(side);
        return k >= 0 && attacked(b, k, -side);
    }

    boolean inCheck() {
        return inCheck(white ? 1 : -1);
    }

    static boolean attacked(int[] b, int sq, int by) {
        int r = sq / 8, f = sq % 8;
        int pr = r - by;
        if (pr >= 0 && pr < 8) {
            for (int df = -1; df <= 1; df += 2) {
                int nf = f + df;
                if (nf >= 0 && nf < 8 && b[pr * 8 + nf] == by * P) return true;
            }
        }
        for (int[] d : KN) {
            int nr = r + d[0], nf = f + d[1];
            if (nr >= 0 && nr < 8 && nf >= 0 && nf < 8 && b[nr * 8 + nf] == by * N) return true;
        }
        for (int[] d : KING) {
            int nr = r + d[0], nf = f + d[1];
            if (nr >= 0 && nr < 8 && nf >= 0 && nf < 8 && b[nr * 8 + nf] == by * K) return true;
        }
        for (int[] d : ORTH) if (ray(b, r, f, d, by * R, by * Q)) return true;
        for (int[] d : DIAG) if (ray(b, r, f, d, by * B, by * Q)) return true;
        return false;
    }

    private static boolean ray(int[] b, int r, int f, int[] d, int p1, int p2) {
        r += d[0];
        f += d[1];
        while (r >= 0 && r < 8 && f >= 0 && f < 8) {
            int v = b[r * 8 + f];
            if (v != 0) return v == p1 || v == p2;
            r += d[0];
            f += d[1];
        }
        return false;
    }

    boolean insufficient() {
        int minors = 0, bishopColor = -1;
        boolean bishopsOnly = true, sameColor = true;
        for (int sq = 0; sq < 64; sq++) {
            int t = Math.abs(b[sq]);
            if (t == 0 || t == K) continue;
            if (t == P || t == R || t == Q) return false;
            minors++;
            if (t == B) {
                int col = (sq / 8 + sq % 8) % 2;
                if (bishopColor == -1) bishopColor = col;
                else if (bishopColor != col) sameColor = false;
            } else bishopsOnly = false;
        }
        return minors <= 1 || (bishopsOnly && sameColor);
    }

    String key() {
        StringBuilder sb = new StringBuilder(80);
        for (int v : b) sb.append((char) ('A' + v + 7));
        sb.append(white ? 'w' : 'b');
        for (int r : rook) sb.append((char) ('a' + r + 1));
        sb.append(ep);
        return sb.toString();
    }

    // ------------------------------------------------------------------ move generation

    List<Move> legalMoves() {
        int side = white ? 1 : -1;
        List<Move> pseudo = new ArrayList<>();
        for (int sq = 0; sq < 64; sq++) if (b[sq] * side > 0) gen(sq, side, pseudo);
        List<Move> out = new ArrayList<>();
        for (Move m : pseudo) if (!apply(m).inCheck(side)) out.add(m);
        castles(side, out);
        return out;
    }

    private void gen(int sq, int side, List<Move> out) {
        int t = Math.abs(b[sq]);
        int r = sq / 8, f = sq % 8;
        switch (t) {
            case P -> pawn(sq, side, r, f, out);
            case N -> {
                for (int[] d : KN) step(sq, side, r + d[0], f + d[1], out);
            }
            case B -> slide(sq, side, DIAG, out);
            case R -> slide(sq, side, ORTH, out);
            case Q -> {
                slide(sq, side, DIAG, out);
                slide(sq, side, ORTH, out);
            }
            case K -> {
                for (int[] d : KING) step(sq, side, r + d[0], f + d[1], out);
            }
            default -> {
            }
        }
    }

    private void step(int from, int side, int r, int f, List<Move> out) {
        if (r < 0 || r > 7 || f < 0 || f > 7) return;
        int to = r * 8 + f;
        if (b[to] * side <= 0) out.add(Move.normal(from, to));
    }

    private void slide(int from, int side, int[][] dirs, List<Move> out) {
        for (int[] d : dirs) {
            int r = from / 8 + d[0], f = from % 8 + d[1];
            while (r >= 0 && r < 8 && f >= 0 && f < 8) {
                int to = r * 8 + f;
                if (b[to] == 0) out.add(Move.normal(from, to));
                else {
                    if (b[to] * side < 0) out.add(Move.normal(from, to));
                    break;
                }
                r += d[0];
                f += d[1];
            }
        }
    }

    private void pawn(int sq, int side, int r, int f, List<Move> out) {
        int nr = r + side;
        if (nr < 0 || nr > 7) return;
        int promoRank = side == 1 ? 7 : 0, startRank = side == 1 ? 1 : 6;
        int fwd = nr * 8 + f;
        if (b[fwd] == 0) {
            addPawn(out, sq, fwd, nr == promoRank);
            int two = (r + 2 * side) * 8 + f;
            if (r == startRank && b[two] == 0) out.add(Move.normal(sq, two));
        }
        for (int df = -1; df <= 1; df += 2) {
            int nf = f + df;
            if (nf < 0 || nf > 7) continue;
            int to = nr * 8 + nf;
            if (b[to] * side < 0) addPawn(out, sq, to, nr == promoRank);
            else if (to == ep && b[to] == 0) out.add(new Move(sq, to, 0, false, -1, true));
        }
    }

    private static void addPawn(List<Move> out, int from, int to, boolean promo) {
        if (!promo) {
            out.add(Move.normal(from, to));
            return;
        }
        for (int p : new int[]{Q, R, B, N}) out.add(new Move(from, to, p, false, -1, false));
    }

    private void castles(int side, List<Move> out) {
        int idx0 = side == 1 ? 0 : 2;
        int rank = side == 1 ? 0 : 7;
        int ksq = -1;
        for (int f = 0; f < 8; f++) if (b[rank * 8 + f] == side * K) ksq = rank * 8 + f;
        if (ksq < 0) return;
        if (rook[idx0] < 0 && rook[idx0 + 1] < 0) return;
        if (attacked(b, ksq, -side)) return;
        int kf = ksq % 8;
        for (int s = 0; s < 2; s++) {
            int rf = rook[idx0 + s];
            if (rf < 0) continue;
            int rsq = rank * 8 + rf;
            if (b[rsq] != side * R) continue;
            int kTof = s == 1 ? 6 : 2, rTof = s == 1 ? 5 : 3;
            int lo = Math.min(Math.min(kf, kTof), Math.min(rf, rTof));
            int hi = Math.max(Math.max(kf, kTof), Math.max(rf, rTof));
            boolean ok = true;
            for (int f = lo; f <= hi && ok; f++) {
                int q = rank * 8 + f;
                if (q != ksq && q != rsq && b[q] != 0) ok = false;
            }
            if (!ok) continue;
            int[] tmp = b.clone();
            tmp[ksq] = 0;
            tmp[rsq] = 0;
            int stepF = Integer.signum(kTof - kf);
            for (int f = kf; ; f += stepF) {
                if (attacked(tmp, rank * 8 + f, -side)) {
                    ok = false;
                    break;
                }
                if (f == kTof) break;
            }
            if (!ok) continue;
            Move m = new Move(ksq, rank * 8 + kTof, 0, true, rsq, false);
            if (!apply(m).inCheck(side)) out.add(m);
        }
    }

    Position apply(Move m) {
        Position n = copy();
        int side = white ? 1 : -1;
        int pc = b[m.from()];
        int t = Math.abs(pc);
        int idx0 = side == 1 ? 0 : 2;
        int homeRank = side == 1 ? 0 : 7;
        boolean capture = !m.castle() && (b[m.to()] != 0 || m.ep());
        n.ep = -1;
        if (m.castle()) {
            int rank = m.from() / 8;
            int rTo = rank * 8 + (m.to() % 8 == 6 ? 5 : 3);
            n.b[m.from()] = 0;
            n.b[m.rookFrom()] = 0;
            n.b[m.to()] = side * K;
            n.b[rTo] = side * R;
            n.rook[idx0] = -1;
            n.rook[idx0 + 1] = -1;
        } else {
            if (m.ep()) n.b[(m.from() / 8) * 8 + m.to() % 8] = 0;
            int tgt = b[m.to()];
            n.b[m.to()] = m.promo() != 0 ? side * m.promo() : pc;
            n.b[m.from()] = 0;
            if (t == P && Math.abs(m.to() / 8 - m.from() / 8) == 2) {
                int tr = m.to() / 8, tf = m.to() % 8;
                for (int df = -1; df <= 1; df += 2) {
                    int nf = tf + df;
                    if (nf >= 0 && nf < 8 && b[tr * 8 + nf] == -side * P) n.ep = (m.from() + m.to()) / 2;
                }
            }
            if (t == K) {
                n.rook[idx0] = -1;
                n.rook[idx0 + 1] = -1;
            }
            if (t == R && m.from() / 8 == homeRank) {
                for (int s = 0; s < 2; s++) if (n.rook[idx0 + s] == m.from() % 8) n.rook[idx0 + s] = -1;
            }
            if (Math.abs(tgt) == R && m.to() / 8 == 7 - homeRank) {
                int oi = side == 1 ? 2 : 0;
                for (int s = 0; s < 2; s++) if (n.rook[oi + s] == m.to() % 8) n.rook[oi + s] = -1;
            }
        }
        n.halfmove = (t == P || capture) ? 0 : halfmove + 1;
        if (!white) n.fullmove++;
        n.white = !white;
        return n;
    }
}
