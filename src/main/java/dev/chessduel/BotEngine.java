package dev.chessduel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** Small alpha-beta engine. Weaker bots search shallower, pick near-best moves and sometimes blunder. */
final class BotEngine {
    private static final int INF = 1_000_000, MATE = 100_000;
    private static final int[] VAL = {0, 100, 320, 330, 500, 900, 0};
    private static final Random RNG = new Random();

    private BotEngine() {
    }

    static int evaluate(Position p, int side) {
        int sum = 0;
        for (int sq = 0; sq < 64; sq++) {
            int pc = p.b[sq];
            if (pc == 0) continue;
            int t = Math.abs(pc), r = sq / 8, f = sq % 8;
            int rr = pc > 0 ? r : 7 - r;
            int v = VAL[t];
            double dist = Math.max(Math.abs(f - 3.5), Math.abs(r - 3.5));
            switch (t) {
                case Position.P -> v += rr * 6 + (f >= 2 && f <= 5 ? rr * 2 : 0);
                case Position.N, Position.B -> v += (int) (8 * (3.5 - dist));
                case Position.Q -> v += (int) (2 * (3.5 - dist));
                case Position.R -> v += rr == 6 ? 15 : 0;
                case Position.K -> v += rr == 0 ? 10 : -rr * 3;
                default -> {
                }
            }
            sum += pc > 0 ? v : -v;
        }
        return side == 1 ? sum : -sum;
    }

    private static int score(Position p) {
        return evaluate(p, p.white ? 1 : -1);
    }

    private static boolean tactical(Position p, Move m) {
        return m.promo() != 0 || m.ep() || (!m.castle() && p.b[m.to()] != 0);
    }

    private static void order(Position p, List<Move> moves) {
        moves.sort(Comparator.comparingInt((Move m) -> {
            int s = 0;
            if (!m.castle() && p.b[m.to()] != 0) s += 10 * VAL[Math.abs(p.b[m.to()])] - VAL[Math.abs(p.b[m.from()])] / 10;
            if (m.promo() != 0) s += 800;
            return -s;
        }));
    }

    private static int quiesce(Position p, int alpha, int beta, int qd) {
        int stand = score(p);
        if (stand >= beta) return beta;
        if (stand > alpha) alpha = stand;
        if (qd >= 4) return alpha;
        List<Move> caps = new ArrayList<>();
        for (Move m : p.legalMoves()) if (tactical(p, m)) caps.add(m);
        order(p, caps);
        for (Move m : caps) {
            int s = -quiesce(p.apply(m), -beta, -alpha, qd + 1);
            if (s >= beta) return beta;
            if (s > alpha) alpha = s;
        }
        return alpha;
    }

    private static int search(Position p, int depth, int alpha, int beta, int ply) {
        List<Move> moves = p.legalMoves();
        if (moves.isEmpty()) return p.inCheck() ? -MATE + ply : 0;
        if (p.halfmove >= 100 || p.insufficient()) return 0;
        if (depth <= 0) return quiesce(p, alpha, beta, 0);
        order(p, moves);
        for (Move m : moves) {
            int s = -search(p.apply(m), depth - 1, -beta, -alpha, ply + 1);
            if (s >= beta) return beta;
            if (s > alpha) alpha = s;
        }
        return alpha;
    }

    /** Safe to call off the main thread: only reads the (immutable-by-convention) position it is given. */
    static Move choose(Position p, BotProfile bot) {
        List<Move> moves = p.legalMoves();
        if (moves.isEmpty()) return null;
        if (bot.blunder() > 0 && RNG.nextInt(100) < bot.blunder()) return moves.get(RNG.nextInt(moves.size()));
        order(p, moves);
        int depth = Math.max(1, bot.depth());
        Move best = moves.get(0);
        if (bot.margin() <= 0) {
            int alpha = -INF;
            for (Move m : moves) {
                int s = -search(p.apply(m), depth - 1, -INF, -alpha, 1);
                if (s > alpha) {
                    alpha = s;
                    best = m;
                }
            }
            return best;
        }
        int[] scores = new int[moves.size()];
        int top = -INF;
        for (int i = 0; i < moves.size(); i++) {
            scores[i] = -search(p.apply(moves.get(i)), depth - 1, -INF, INF, 1);
            top = Math.max(top, scores[i]);
        }
        List<Move> pool = new ArrayList<>();
        for (int i = 0; i < moves.size(); i++) if (scores[i] >= top - bot.margin()) pool.add(moves.get(i));
        return pool.get(RNG.nextInt(pool.size()));
    }
}
