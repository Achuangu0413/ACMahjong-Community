package com.achuanrorb.acmahjong.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Server-only snapshot before the opening win decision. Wall runs head to exposed gold. */
public record Opening(int dealer, List<List<Tile>> hands, List<List<Tile>> flowers, List<Tile> wall) {
    public Opening {
        if (dealer < 0 || dealer >= 4) throw new IllegalArgumentException("dealer");
        hands = hands.stream().map(List::copyOf).toList();
        flowers = flowers.stream().map(List::copyOf).toList();
        wall = List.copyOf(wall);
    }

    public Tile gold() { return wall.getLast(); }

    public int reserve() {
        return Wall.reserve(flowers, 0, 0);
    }

    public static Opening deal(int dealer, List<Tile> order) {
        return deal(dealer, order, seat -> {});
    }

    // Only public flower owners, in replacement order. Never export draws or the wall.
    static Opening deal(int dealer, List<Tile> order, java.util.function.IntConsumer flowerOwner) {
        if (dealer < 0 || dealer >= 4) throw new IllegalArgumentException("dealer");
        var wall = new ArrayDeque<>(order);
        int size=FuzhouRules.INSTANCE.handSize();
        if (wall.size()!=FuzhouRules.INSTANCE.deck().size()) throw new IllegalArgumentException("expected 144 tiles");
        int[] counts = new int[Tile.values().length];
        for (Tile tile : wall) {
            if (++counts[tile.ordinal()] > tile.copies()) throw new IllegalArgumentException("extra " + tile);
        }
        var hands = new ArrayList<List<Tile>>();
        var flowers = new ArrayList<List<Tile>>();
        for (int seat = 0; seat < 4; seat++) {
            hands.add(new ArrayList<>());
            flowers.add(new ArrayList<>());
        }
        // Four rounds of four, then one extra for dealer. Same seat numbering as PracticeRound.
        for (int i = 0; i < 4*size+1; i++) {
            int seat = Math.floorMod(dealer - i / 4, 4);
            Tile tile = wall.removeFirst();
            (tile.isFlower() ? flowers : hands).get(seat).add(tile);
        }
        // Even all 36 flowers plus 65 numbered tiles leave 43, above the maximum opening reserve (32).
        boolean repeat;
        do {
            repeat = false;
            for (int offset = 0; offset < 4; offset++) {
                int seat = Math.floorMod(dealer - offset, 4);
                int missing = (seat == dealer ? size+1 : size) - hands.get(seat).size();
                for (int i = 0; i < missing; i++) {
                    flowerOwner.accept(seat);
                    Tile tile = wall.removeLast();
                    if (tile.isFlower()) {
                        flowers.get(seat).add(tile);
                        repeat = true;
                    } else {
                        hands.get(seat).add(tile);
                    }
                }
            }
        } while (repeat);
        while (wall.getLast().isFlower()) {
            flowerOwner.accept(dealer);
            flowers.get(dealer).add(wall.removeLast());
        }
        return new Opening(dealer, hands, flowers, List.copyOf(wall));
    }
}
