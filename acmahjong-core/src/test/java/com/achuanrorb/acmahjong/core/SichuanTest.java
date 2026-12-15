package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.SichuanRules.*;
import static com.achuanrorb.acmahjong.core.SichuanRules.Suit.*;
import static com.achuanrorb.acmahjong.core.SichuanHand.*;

class SichuanTest {
    @Test void isolatedDeckAndModes() {
        assertEquals(108, DECK.size());
        for (Tile t : Tile.values()) assertEquals(t.ordinal() < 27 ? 4 : 0, Collections.frequency(DECK, t));
        assertEquals(SichuanRules.shuffled(17), SichuanRules.shuffled(17));
        assertTrue(BLOOD_BATTLE.retireAfterWin);
        assertFalse(BLOOD_FLOW.retireAfterWin);
        assertEquals(List.of(FuzhouRules.INSTANCE, GuangzhouRules.INSTANCE, SichuanMode.BATTLE,SichuanMode.FLOW), MahjongRules.available());
    }

    @Test void allSeatsPreserveOrderAndEveryCopy() {
        for (int seed = 0; seed < 100; seed++) for (int dealer = 0; dealer < 4; dealer++) {
            var order = SichuanRules.shuffled(seed);
            var deal = BLOOD_BATTLE.deal(dealer, order);
            var all = new ArrayList<>(deal.wall());
            assertEquals(order.subList(53, 108), deal.wall());
            for (int i = 0; i < 4; i++) {
                var expected = new ArrayList<Tile>();
                for (int j = 4*i; j < 48; j += 16) expected.addAll(order.subList(j, j+4));
                expected.add(order.get(48+i));
                if (i == 0) expected.add(order.get(52));
                assertEquals(expected, deal.hands().get(Math.floorMod(dealer-i, 4)));
                all.addAll(deal.hands().get(Math.floorMod(dealer-i, 4)));
            }
            assertEquals(DECK, all.stream().sorted().toList());
        }
    }

    @Test void invalidDeckAndSeats() {
        for (int seat : List.of(-1, 4)) assertThrows(IllegalArgumentException.class, () -> BLOOD_BATTLE.deal(seat, DECK));
        assertThrows(IllegalArgumentException.class, () -> BLOOD_BATTLE.deal(0, Tile.deck()));
        for (Tile t : List.of(EAST, SPRING, WAN2)) {
            var order = new ArrayList<>(DECK);
            order.set(0, t);
            assertThrows(IllegalArgumentException.class, () -> BLOOD_BATTLE.deal(0, order));
        }
    }

    @Test void immutableSnapshots() {
        var order = new ArrayList<>(DECK);
        var deal = BLOOD_FLOW.deal(1, order);
        order.clear();
        assertEquals(55, deal.wall().size());
        assertThrows(UnsupportedOperationException.class, () -> deal.hands().getFirst().clear());
        assertThrows(UnsupportedOperationException.class, () -> deal.wall().clear());
        assertThrows(UnsupportedOperationException.class, () -> deal.hands().clear());
    }

    @Test void missingSuitIncludesExposedTilesAndBlocksWaits() {
        var hand = List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,TONG1,TONG1,TONG1,TONG2,TONG2);
        for (var kind : List.of(Meld.Kind.PUNG,Meld.Kind.OPEN_KONG,Meld.Kind.ADDED_KONG,Meld.Kind.CONCEALED_KONG)) {
            int n = kind == Meld.Kind.PUNG ? 3 : 4;
            var melds = List.of(new Meld(kind, Collections.nCopies(n, WAN9), 1));
            assertTrue(candidates(hand, melds, TIAO).complete());
            assertFalse(candidates(hand, melds, WAN).complete());
            var blocked = List.of(new Meld(kind, Collections.nCopies(n, TIAO9), 1));
            assertFalse(candidates(hand, blocked, TIAO).complete());
            assertTrue(waits(hand.subList(0,10), blocked, TIAO).isEmpty());
        }
    }

    @Test void sequencesStayInTheirSuit() {
        var hand = List.of(WAN8,WAN9,TONG1,TONG2,TONG3,TONG4,TONG5,TONG6,TONG7,WAN1,WAN1,WAN1,WAN3,WAN3);
        assertFalse(candidates(hand, List.of(), TIAO).complete());
    }

    @Test void noChowHonorsFlowersOrFifthCopy() {
        var hand = List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,TONG1,TONG1,TONG1,TONG2,TONG2);
        for (var meld : List.of(new Meld(Meld.Kind.CHOW,List.of(WAN1,WAN2,WAN3),0),
                new Meld(Meld.Kind.PUNG,List.of(EAST,EAST,EAST),0), new Meld(Meld.Kind.PUNG,List.of(SPRING,SPRING,SPRING),0),
                new Meld(Meld.Kind.PUNG,List.of(TONG1,TONG1,TONG1),0))) {
            assertThrows(IllegalArgumentException.class, () -> candidates(hand, List.of(meld), TIAO));
        }
        assertThrows(IllegalArgumentException.class, () -> waits(hand, List.of(), WAN));
    }

    @Test void retainAmbiguousShapesAndQuadPairs() {
        var both = candidates(List.of(WAN1,WAN1,WAN2,WAN2,WAN3,WAN3,WAN4,WAN4,WAN5,WAN5,WAN6,WAN6,WAN7,WAN7), List.of(), TIAO);
        assertTrue(both.sevenPairs());
        assertTrue(both.standard().size() > 1);
        var quad = List.of(WAN1,WAN1,WAN1,WAN1,WAN4,WAN4,WAN7,WAN7,TONG1,TONG1,TONG4,TONG4,TONG9,TONG9);
        assertTrue(candidates(quad, List.of(), TIAO).sevenPairs());
        assertEquals(List.of(TONG9), waits(quad.subList(0,13), List.of(), TIAO));
    }

    @Test void waitsMatchEveryLegalDraw() {
        var full = List.of(WAN1,WAN1,WAN1,WAN2,WAN2,WAN2,WAN3,WAN3,WAN3,WAN4,WAN5,WAN6,TONG1,TONG1);
        for (int i = 0; i < full.size(); i++) {
            var hand = new ArrayList<>(full);
            hand.remove(i);
            var expected = new ArrayList<Tile>();
            for (var t : FACES) {
                hand.add(t);
                if (candidates(hand, List.of(), TIAO).complete()) expected.add(t);
                hand.removeLast();
            }
            assertEquals(expected, waits(hand, List.of(), TIAO));
        }
    }

    @Test void mustDiscardMissingSuitFirst() {
        var hand = List.of(WAN1,TIAO9,TONG2);
        assertFalse(canDiscard(hand, 0, TIAO));
        assertTrue(canDiscard(hand, 1, TIAO));
        assertFalse(canDiscard(hand, 3, TIAO));
        assertTrue(canDiscard(List.of(WAN1,TONG2), 0, TIAO));
    }
}
