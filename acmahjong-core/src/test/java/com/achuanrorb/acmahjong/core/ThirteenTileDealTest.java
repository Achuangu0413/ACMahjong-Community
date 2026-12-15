package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.ThirteenTileHand.DECK;
import static org.junit.jupiter.api.Assertions.*;

class ThirteenTileDealTest {
    @Test void allDealersKeepEveryTileAndTakeTheExtraDraw() {
        for (int seed = 0; seed < 100; seed++) {
            int dealer = seed % 4;
            var order = new ArrayList<>(DECK);
            Collections.shuffle(order, new Random(seed));
            var deal = ThirteenTileDeal.deal(dealer, order);
            for (int offset = 0; offset < 4; offset++) {
                var hand = deal.hands().get(Math.floorMod(dealer - offset, 4));
                assertEquals(offset == 0 ? 14 : 13, hand.size());
                assertEquals(order.subList(offset*4, offset*4+4), hand.subList(0,4));
                assertEquals(order.get(48+offset), hand.get(12));
            }
            assertEquals(order.get(52), deal.hands().get(dealer).getLast());
            assertEquals(order.subList(53,136), deal.wall());
            order.clear();
            assertEquals(83, deal.wall().size());
            assertThrows(UnsupportedOperationException.class, () -> deal.hands().getFirst().clear());
        }
    }

    @Test void rejectsWrongDeckAndSeats() {
        assertThrows(IllegalArgumentException.class, () -> ThirteenTileDeal.deal(4, DECK));
        assertThrows(IllegalArgumentException.class, () -> ThirteenTileDeal.deal(0, Tile.deck()));
        var broken = new ArrayList<>(DECK);
        broken.set(0, Tile.WHITE);
        assertThrows(IllegalArgumentException.class, () -> ThirteenTileDeal.deal(0, broken));
    }
}
