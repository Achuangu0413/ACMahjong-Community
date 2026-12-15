package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Faces, not physical copies. Only the three numbered suits form hands. */
public enum Tile {
    WAN1, WAN2, WAN3, WAN4, WAN5, WAN6, WAN7, WAN8, WAN9,
    TONG1, TONG2, TONG3, TONG4, TONG5, TONG6, TONG7, TONG8, TONG9,
    TIAO1, TIAO2, TIAO3, TIAO4, TIAO5, TIAO6, TIAO7, TIAO8, TIAO9,
    EAST, SOUTH, WEST, NORTH, RED, GREEN, WHITE,
    SPRING, SUMMER, AUTUMN, WINTER, PLUM, ORCHID, BAMBOO, CHRYSANTHEMUM;

    public boolean isFlower() { return ordinal() >= EAST.ordinal(); }
    public int copies() { return ordinal() >= SPRING.ordinal() ? 1 : 4; }

    public static List<Tile> deck() {
        var tiles = new ArrayList<Tile>(144);
        for (Tile tile : values()) tiles.addAll(Collections.nCopies(tile.copies(), tile));
        return List.copyOf(tiles);
    }

    public static List<Tile> shuffled(long seed) {
        var tiles = new ArrayList<>(deck());
        Collections.shuffle(tiles, new Random(seed));
        return List.copyOf(tiles);
    }
}
