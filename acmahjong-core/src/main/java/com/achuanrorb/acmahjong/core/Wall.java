package com.achuanrorb.acmahjong.core;

import java.util.ArrayDeque;
import java.util.List;

/** Exposed gold counts towards the reserve but is never drawn in play. */
final class Wall {
    private final ArrayDeque<Tile> tiles;
    private final Tile exposed;

    Wall(List<Tile> order) {
        tiles = new ArrayDeque<>(order);
        exposed = tiles.removeLast();
    }

    static int reserve(List<List<Tile>> flowers, int openKongs, int concealedKongs) {
        int reserved = 18 + openKongs + 2 * concealedKongs;
        for (var row : flowers) {
            if (row.size() < 4) continue;
            int[] counts = new int[Tile.values().length];
            for (Tile tile : row) if (++counts[tile.ordinal()] == 4) reserved += 2;
        }
        return reserved;
    }

    int size() { return tiles.size() + 1; }
    boolean canDraw(int reserve) { return size() > reserve; }

    Tile draw(boolean replacement, int reserve) {
        if (!canDraw(reserve)) throw new IllegalStateException("reserved wall");
        return replacement ? tiles.removeLast() : tiles.removeFirst();
    }

    List<Tile> snapshot() {
        var copy = new java.util.ArrayList<>(tiles);
        copy.add(exposed);
        return List.copyOf(copy);
    }
}
