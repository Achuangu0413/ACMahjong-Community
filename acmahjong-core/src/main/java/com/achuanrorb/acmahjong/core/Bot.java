package com.achuanrorb.acmahjong.core;

import java.util.List;
import static com.achuanrorb.acmahjong.core.Round.Response;

/** Stateless seat policy. No table, wall, seed or other seats' hands. */
public final class Bot {
    private Bot() {}
    private static final int GROUP = 30;

    public static Tile discard(List<Tile> hand, Tile gold) {
        int[] counts = counts(hand, gold);
        Tile best = null;
        int value = -1;
        for (Tile tile : hand) {
            if (tile == gold) continue;
            counts[tile.ordinal()]--;
            int score = score(counts);
            counts[tile.ordinal()]++;
            if (score > value) {
                best = tile;
                value = score;
            }
        }
        if (best == null) throw new IllegalStateException("No legal discard");
        return best;
    }

    /** Null means pass. Compare the best remaining shape after the mandatory discard. */
    public static Response respond(List<Tile> hand, Tile gold, Tile offered, List<Response> legal) {
        if (legal.contains(Response.WIN)) return Response.WIN;
        int[] counts = counts(hand, gold);
        int best = score(counts);
        Response choice = null;
        for (Response action : legal) {
            int[] left = counts.clone();
            for (Tile t : Round.required(action, offered)) left[t.ordinal()]--;
            int value = -1;
            if (action == Response.OPEN_KONG) value = GROUP + score(left) + 2;
            else for (int i = 0; i < left.length; i++) {
                if (left[i] == 0) continue;
                left[i]--;
                value = Math.max(value, GROUP + score(left));
                left[i]++;
            }
            if (value > best) {
                best = value;
                choice = action;
            }
        }
        return choice;
    }

    private static int[] counts(List<Tile> hand, Tile gold) {
        int[] counts = new int[gold == null ? Tile.SPRING.ordinal() : Tile.EAST.ordinal()];
        for (Tile t : hand) if (t != gold) counts[t.ordinal()]++;
        return counts;
    }

    private static int score(int[] c) {
        int score = suit(c, 0, 9) + suit(c, 9, 18) + suit(c, 18, 27);
        for (int i = 27; i < c.length; i++) score += c[i] >= 3 ? GROUP : c[i] == 2 ? 13 : 0;
        return score;
    }

    // Each tile contributes once. Prefer complete groups, then pairs and open waits.
    private static int suit(int[] c, int i, int end) {
        while (i < end && c[i] == 0) i++;
        if (i == end) return 0;
        c[i]--;
        int best = (i % 9 == 0 || i % 9 == 8 ? 0 : 1) + suit(c, i, end);
        if (c[i] > 0) {
            c[i]--;
            best = Math.max(best, 13 + suit(c, i, end));
            if (c[i] > 0) {
                c[i]--;
                best = Math.max(best, GROUP + suit(c, i, end));
                c[i]++;
            }
            c[i]++;
        }
        if (i + 2 < end && c[i+2] > 0) {
            c[i+2]--;
            best = Math.max(best, 8 + suit(c, i, end));
            if (c[i+1] > 0) {
                c[i+1]--;
                best = Math.max(best, GROUP + suit(c, i, end));
                c[i+1]++;
            }
            c[i+2]++;
        }
        if (i + 1 < end && c[i+1] > 0) {
            c[i+1]--;
            int wait = i % 9 == 0 || i + 2 == end ? 8 : 12;
            best = Math.max(best, wait + suit(c, i, end));
            c[i+1]++;
        }
        c[i]++;
        return best;
    }
}
