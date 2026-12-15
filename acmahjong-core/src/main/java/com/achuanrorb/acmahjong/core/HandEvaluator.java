package com.achuanrorb.acmahjong.core;

import java.util.List;
import java.util.Optional;

/** F04/F05. The caller validates declared melds and decides who may claim the event. */
public final class HandEvaluator {
    private HandEvaluator() {}

    public enum Source { DISCARD, DRAW, REPLACEMENT, DEALER_OPENING, CLAIM_GOLD }

    public enum Win {
        DISCARD(1), SELF_DRAW(2), THREE_GOLD(3), GOLD_PAIR(4), CLAIM_GOLD(5), GOLD_TRIPLET(8);

        private final int multiplier;
        Win(int multiplier) { this.multiplier = multiplier; }
        public int multiplier() { return multiplier; }
    }

    /** Concealed tiles before adding the winning tile. A declared kong counts as one meld. */
    public static Optional<Win> evaluate(List<Tile> before, int melds, Tile incoming, Tile gold, Source source) {
        if (melds < 0 || melds > 5 || before.size() != 16 - 3 * melds)
            throw new IllegalArgumentException("wrong concealed hand size or meld count");
        if (gold.isFlower() || incoming.isFlower() || source == null)
            throw new IllegalArgumentException("invalid gold, incoming tile or source");
        if ((source == Source.DISCARD && incoming == gold)
                || (source == Source.CLAIM_GOLD && incoming != gold))
            throw new IllegalArgumentException("invalid incoming tile for source");
        int[] counts = new int[Tile.EAST.ordinal()];
        counts[incoming.ordinal()]++;
        for (Tile tile : before) {
            if (tile.isFlower() || ++counts[tile.ordinal()] > 4)
                throw new IllegalArgumentException("invalid concealed tile: " + tile);
        }
        int wild = counts[gold.ordinal()];
        if (wild == 4 && source != Source.CLAIM_GOLD)
            throw new IllegalArgumentException("exposed gold is still on wall");
        counts[gold.ordinal()] = 0;

        // Reserve the special group first. Search in payout order, not first-found split order.
        if (wild >= 3 && complete(counts, wild - 3, true)) return Optional.of(Win.GOLD_TRIPLET);
        if (source == Source.CLAIM_GOLD)
            return complete(counts, wild, true) ? Optional.of(Win.CLAIM_GOLD) : Optional.empty();
        if (wild >= 2 && complete(counts, wild - 2, false)) return Optional.of(Win.GOLD_PAIR);
        if (wild == 3 && incoming == gold && (source == Source.DRAW || source == Source.REPLACEMENT))
            return Optional.of(Win.THREE_GOLD);
        if (!complete(counts, wild, true)) return Optional.empty();
        return Optional.of(source == Source.DISCARD ? Win.DISCARD : Win.SELF_DRAW);
    }

    private static boolean complete(int[] counts, int wild, boolean needsPair) {
        int first = 0;
        while (first < counts.length && counts[first] == 0) first++;
        if (first == counts.length) return wild % 3 == (needsPair ? 2 : 0);

        // A natural copy can always replace a wildcard here: move that wildcard to its other use.
        if (needsPair && identical(counts, first, wild, 2, false)) return true;
        if (identical(counts, first, wild, 3, needsPair)) return true;

        // Gold may fill ranks below the lowest natural tile, including both gaps in 7-8-9.
        int suit = first / 9 * 9;
        for (int start = Math.max(suit, first - 2); start <= Math.min(first, suit + 6); start++) {
            int[] rest = counts.clone();
            int remaining = wild;
            for (int i = start; i < start + 3; i++) {
                if (rest[i] > 0) rest[i]--;
                else remaining--;
            }
            if (remaining >= 0 && complete(rest, remaining, needsPair)) return true;
        }
        return false;
    }

    private static boolean identical(int[] counts, int face, int wild, int size, boolean needsPair) {
        int used = Math.min(size, counts[face]);
        if (size - used > wild) return false;
        counts[face] -= used;
        boolean won = complete(counts, wild - (size - used), needsPair);
        counts[face] += used;
        return won;
    }
}
