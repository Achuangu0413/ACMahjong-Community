package com.achuanrorb.acmahjong.core;

import java.util.*;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;

/** Structural candidates only. Claim rights and fan selection belong to later stages. */
final class SichuanHand {
    private SichuanHand() {}

    record Candidates(List<ThirteenTileHand.Shape> standard, boolean sevenPairs) {
        boolean complete() { return sevenPairs || !standard.isEmpty(); }
    }

    static boolean canDiscard(List<Tile> hand, int index, Suit missing) {
        Objects.requireNonNull(missing);
        return index >= 0 && index < hand.size() && (Suit.of(hand.get(index)) == missing
                || hand.stream().noneMatch(t -> Suit.of(t) == missing));
    }

    private static boolean clear(List<Tile> hand, List<Meld> melds, Suit missing) {
        Objects.requireNonNull(missing);
        boolean clear = true;
        for (Tile tile : hand) if (Suit.of(tile) == missing) clear = false;
        for (var meld : melds) {
            if (meld.kind() == Meld.Kind.CHOW) throw new IllegalArgumentException("No chow in Sichuan");
            for (Tile tile : meld.tiles()) if (Suit.of(tile) == missing) clear = false;
        }
        return clear;
    }

    static Candidates candidates(List<Tile> hand, List<Meld> melds, Suit missing) {
        boolean eligible = clear(hand, melds, missing);
        var shapes = ThirteenTileHand.shapes(hand, melds);
        if (!eligible) return new Candidates(List.of(), false);
        // Four identical concealed tiles contribute two pairs. Preserve ambiguous shapes.
        boolean pairs = melds.isEmpty() && hand.stream().allMatch(t -> Collections.frequency(hand, t) % 2 == 0);
        return new Candidates(shapes, pairs);
    }

    static List<Tile> waits(List<Tile> hand, List<Meld> melds, Suit missing) {
        boolean eligible = clear(hand, melds, missing);
        var standard = ThirteenTileHand.waits(hand, melds);
        if (!eligible) return List.of();
        var result = EnumSet.noneOf(Tile.class);
        for (Tile tile : standard) if (Suit.of(tile) != missing) result.add(tile);
        if (melds.isEmpty()) {
            var odd = EnumSet.noneOf(Tile.class);
            for (Tile tile : hand) if (!odd.add(tile)) odd.remove(tile);
            if (odd.size() == 1) result.addAll(odd);
        }
        return List.copyOf(result);
    }
}
