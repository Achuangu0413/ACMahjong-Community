package com.achuanrorb.acmahjong.core;

import java.util.*;

/** Structural candidates for thirteen-tile play. Scoring, wildcards and claim rights belong to the rules. */
final class ThirteenTileHand {
    private ThirteenTileHand() {}
    private static final int FACES = Tile.SPRING.ordinal();
    private static final List<Tile> TYPES = List.copyOf(EnumSet.range(Tile.WAN1, Tile.WHITE));
    static final List<Tile> DECK = TYPES.stream().flatMap(t -> Collections.nCopies(4, t).stream()).toList();

    // Keep all decompositions so the scoring policy can choose between sequences and triplets.
    record Shape(Tile pair, List<Tile> sequenceStarts, List<Tile> triplets) {
        Shape {
            sequenceStarts = List.copyOf(sequenceStarts);
            triplets = List.copyOf(triplets);
        }
    }

    static List<Shape> shapes(List<Tile> hand, List<Meld> exposed) {
        return split(counts(hand, exposed, 14).concealed());
    }

    static List<Tile> waits(List<Tile> hand, List<Meld> exposed) {
        var state = counts(hand, exposed, 13);
        int[] counts = state.concealed();
        var result = new ArrayList<Tile>();
        for (Tile tile : TYPES) {
            int i = tile.ordinal();
            if (state.known()[i] == 4) continue;
            counts[i]++;
            if (!split(counts).isEmpty()) result.add(tile);
            counts[i]--;
        }
        return List.copyOf(result);
    }

    private record Counts(int[] concealed, int[] known) {}

    private static Counts counts(List<Tile> hand, List<Meld> exposed, int size) {
        if (exposed.size() > 4 || hand.size() + 3 * exposed.size() != size)
            throw new IllegalArgumentException("Wrong hand size");
        int[] counts = new int[FACES];
        for (Tile tile : hand) add(counts, tile);
        int[] known = counts.clone();
        for (Meld group : exposed) {
            var tiles = group.tiles().stream().sorted().toList();
            for (Tile tile : tiles) add(known, tile);
            int sizeNeeded = switch (group.kind()) {
                case PUNG, CHOW -> 3;
                default -> 4;
            };
            if (tiles.size() != sizeNeeded) throw new IllegalArgumentException("Wrong meld size");
            int first = tiles.getFirst().ordinal();
            if (group.kind() == Meld.Kind.CHOW) {
                if (!sequenceStart(first) || tiles.get(1).ordinal() != first + 1 || tiles.get(2).ordinal() != first + 2)
                    throw new IllegalArgumentException("Invalid chow");
            } else if (tiles.getFirst() != tiles.getLast()) throw new IllegalArgumentException("Mixed pung or kong");
        }
        return new Counts(counts, known);
    }

    private static void add(int[] counts, Tile tile) {
        if (tile.ordinal() >= FACES || ++counts[tile.ordinal()] > 4)
            throw new IllegalArgumentException("Invalid tile count for " + tile);
    }

    private static boolean sequenceStart(int i) { return i < Tile.EAST.ordinal() && i % 9 <= 6; }

    private static List<Shape> split(int[] counts) {
        var results = new LinkedHashSet<Shape>();
        for (int i = 0; i < FACES; i++) {
            if (counts[i] < 2) continue;
            counts[i] -= 2;
            groups(counts, TYPES.get(i), new ArrayList<>(), new ArrayList<>(), results);
            counts[i] += 2;
        }
        return List.copyOf(results);
    }

    private static void groups(int[] counts, Tile pair, List<Tile> runs, List<Tile> triples, Set<Shape> out) {
        int i = 0;
        while (i < FACES && counts[i] == 0) i++;
        if (i == FACES) {
            out.add(new Shape(pair, runs, triples));
            return;
        }
        if (counts[i] >= 3) {
            counts[i] -= 3;
            triples.add(TYPES.get(i));
            groups(counts, pair, runs, triples, out);
            triples.removeLast();
            counts[i] += 3;
        }
        if (sequenceStart(i) && counts[i+1] > 0 && counts[i+2] > 0) {
            counts[i]--; counts[i+1]--; counts[i+2]--;
            runs.add(TYPES.get(i));
            groups(counts, pair, runs, triples, out);
            runs.removeLast();
            counts[i]++; counts[i+1]++; counts[i+2]++;
        }
    }
}
