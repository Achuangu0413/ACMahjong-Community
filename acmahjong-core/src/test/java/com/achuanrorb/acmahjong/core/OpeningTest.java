package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class OpeningTest {
    @Test void sortedWallRevealsAllFlowersBeforeGold() {
        var game = Opening.deal(1, deck());
        assertEquals(42, values().length);
        assertEquals(36, game.flowers().get(1).size());
        assertEquals(32, game.reserve());
        assertEquals(43, game.wall().size());
        assertEquals(TIAO9, game.gold());
        assertEquals(TONG8, game.hands().get(1).getLast());
        assertEquals(WAN2, game.hands().get(0).getFirst());
        assertEquals(WAN3, game.hands().get(3).getFirst());
        assertEquals(WAN4, game.hands().get(2).getFirst());
    }

    @Test void newFlowersWaitForNextPassAndRevealFlowersGoToDealer() {
        var order = new ArrayList<>(deck());
        Collections.swap(order, 0, order.indexOf(EAST));
        Collections.swap(order, 1, order.lastIndexOf(EAST));
        Collections.swap(order, 4, order.indexOf(SOUTH));
        int tail = 143;
        for (Tile tile : List.of(WHITE, TIAO1, TIAO2, TIAO3, SPRING, RED, TONG9)) {
            Collections.swap(order, tail--, order.indexOf(tile));
        }
        var game = Opening.deal(0, order);
        assertEquals(List.of(EAST, EAST, WHITE, SPRING, RED), game.flowers().get(0));
        assertEquals(List.of(SOUTH), game.flowers().get(3));
        assertEquals(List.of(TIAO1, TIAO3), game.hands().get(0).subList(15, 17));
        assertEquals(TIAO2, game.hands().get(3).getLast());
        assertEquals(TONG9, game.gold());
        assertEquals(order.subList(65, 138), game.wall());
        assertEquals(18, game.reserve());
    }

    @Test void replayPreservesEveryCopy() {
        for (int seed = 0; seed < 1000; seed++) {
            int dealer = seed % 4;
            var game = Opening.deal(dealer, shuffled(seed));
            assertEquals(game, Opening.deal(dealer, shuffled(seed)));
            assertFalse(game.gold().isFlower());
            var tiles = new ArrayList<>(game.wall());
            for (int seat = 0; seat < 4; seat++) {
                var hand = game.hands().get(seat);
                var flowers = game.flowers().get(seat);
                assertEquals(seat == dealer ? 17 : 16, hand.size());
                assertTrue(hand.stream().noneMatch(Tile::isFlower));
                assertTrue(flowers.stream().allMatch(Tile::isFlower));
                tiles.addAll(hand);
                tiles.addAll(flowers);
            }
            Collections.sort(tiles);
            assertEquals(deck(), tiles);
        }
    }

    @Test void rejectsInvalidInputAndProtectsSnapshot() {
        assertThrows(IllegalArgumentException.class, () -> Opening.deal(-1, deck()));
        assertThrows(IllegalArgumentException.class, () -> Opening.deal(4, deck()));
        assertThrows(IllegalArgumentException.class, () -> Opening.deal(0, deck().subList(1, 144)));
        var order = new ArrayList<>(deck());
        order.set(0, SPRING);
        assertThrows(IllegalArgumentException.class, () -> Opening.deal(0, order));
        var game = Opening.deal(0, deck());
        assertThrows(UnsupportedOperationException.class, () -> game.hands().get(0).clear());
        assertThrows(UnsupportedOperationException.class, () -> game.wall().clear());
    }
}
