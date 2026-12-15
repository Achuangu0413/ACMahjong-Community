package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.List;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class FixedWall {
    static final List<Tile> AB = List.of(WAN1, WAN2, WAN3, WAN4, WAN5, WAN6,
            TIAO1, TIAO2, TIAO3, TIAO4, TIAO5, TIAO6, WAN7, WAN8, WAN9);
    static final List<Tile> SCATTER = List.of(WAN1, WAN2, WAN4, WAN5, WAN7, WAN8,
            TIAO1, TIAO2, TIAO4, TIAO5, TIAO7, TIAO8, TONG1, TONG4, TONG5, TONG7);

    static List<Tile> plus(List<Tile> base, Tile... tiles) {
        var result = new ArrayList<>(base);
        result.addAll(List.of(tiles));
        return result;
    }

    // Build a physical wall in dealer-relative order, including the exposed ninth dot.
    static Opening deal(int dealer, List<Tile> first, List<Tile> second, List<Tile> third, List<Tile> fourth) {
        return Opening.deal(dealer, order(first, second, third, fourth));
    }

    static List<Tile> order(List<Tile> first, List<Tile> second, List<Tile> third, List<Tile> fourth) {
        var order = new ArrayList<Tile>();
        for (int i = 0; i < 16; i += 4) {
            for (var row : List.of(first, second, third, fourth)) order.addAll(row.subList(i, i + 4));
        }
        order.add(first.get(16));
        var rest = new ArrayList<>(deck());
        for (Tile tile : order) assertTrue(rest.remove(tile), tile::name);
        assertTrue(rest.remove(TONG9));
        order.addAll(rest);
        order.add(TONG9);
        return order;
    }
}
