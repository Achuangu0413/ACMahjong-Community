package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class RoundTest {
    private static final List<Tile> MIXED = List.of(WAN1, WAN2, WAN4, WAN5, WAN7, WAN8,
            TIAO1, TIAO2, TIAO4, TIAO5, TIAO7, TIAO8, TONG1, TONG4, TONG5, TONG7);
    private static final List<Tile> NEAR = List.of(WAN1, WAN2, WAN3, WAN4, WAN5, WAN6,
            TIAO1, TIAO2, TIAO3, TIAO4, TIAO5, TIAO6, WAN7, WAN8, TONG2, TONG5);

    // Short wall fixtures isolate end-of-wall transitions; full decks are exercised below.
    private Round fixture(List<Tile> next, List<Tile> flowers, Tile... live) {
        var wall = plusGold(live);
        var dealer = new ArrayList<>(MIXED);
        dealer.add(TONG9);
        return new Round(new Opening(0, List.of(dealer, MIXED, MIXED, next),
                List.of(List.of(), List.of(), List.of(), flowers), wall));
    }

    private static Tile[] shortWall(Tile... draws) {
        var wall = new ArrayList<>(List.of(draws));
        wall.addAll(Collections.nCopies(17, WAN3));
        return wall.toArray(Tile[]::new);
    }

    private void play(Round r, int index) {
        assertTrue(r.discard(r.turn(), index, r.revision()));
        assertTrue(r.resolveWins(Set.of(), r.revision()));
    }

    @Test void rejectWrongSeatGoldAndStaleCommands() {
        var r = fixture(MIXED, List.of(), shortWall(TONG3));
        assertEquals(DISCARD, r.phase());
        assertFalse(r.discard(3, 0, 0));
        assertFalse(r.discard(0, 16, 0));
        assertFalse(r.discard(0, -1, 0));
        assertTrue(r.discard(0, 0, 0));
        assertFalse(r.discard(0, 0, 0));
        assertFalse(r.resolveWins(Set.of(0), 1));
        assertFalse(r.resolveWins(Set.of(), 0));
        assertTrue(r.resolveWins(Set.of(), 1));
        assertFalse(r.resolveWins(Set.of(), 1));
        assertEquals(3, r.turn());
        assertEquals(TONG3, r.hand(3).getLast());
        assertEquals(List.of(WAN1), r.river(0));
        assertEquals(2, r.revision());
    }

    @Test void flowersChainFromTailWithoutTakingExposedGold() {
        var wall = new ArrayList<>(List.of(EAST));
        wall.addAll(Collections.nCopies(17, WAN3));
        wall.addAll(List.of(TONG8, WHITE, SPRING));
        var r = fixture(MIXED, List.of(), wall.toArray(Tile[]::new));
        play(r, 0);
        assertEquals(List.of(EAST, SPRING, WHITE), r.flowers(3));
        assertEquals(TONG8, r.hand(3).getLast());
        assertEquals(18, r.wall().size());
        assertEquals(TONG9, r.wall().getLast());
        assertTrue(r.discard(3, 16, r.revision()));
        assertTrue(r.lastDiscard());
        assertTrue(r.resolveWins(Set.of(), r.revision()));
        assertEquals(EXHAUSTED, r.phase());
        assertTrue(r.winner().isEmpty());
        assertFalse(r.discard(r.turn(), 0, r.revision()));
    }

    @Test void fourthHonorImmediatelyStopsReplacement() {
        var r = fixture(MIXED, List.of(EAST, EAST, EAST), shortWall(EAST, WAN9, WAN8));
        play(r, 0);
        assertEquals(EXHAUSTED, r.phase());
        assertEquals(20, r.reserve());
        assertEquals(20, r.wall().size());
        assertEquals(16, r.hand(3).size());
        assertEquals(4, r.flowers(3).size());
    }

    @Test void acceptanceEightCountsExposedGoldAndBothKongTypes() {
        int reserve = Wall.reserve(List.of(List.of(EAST, EAST, EAST, EAST), List.of(), List.of(), List.of()), 1, 1);
        assertEquals(23, reserve);
        var wall = new Wall(Collections.nCopies(24, WAN1));
        assertTrue(wall.canDraw(reserve));
        wall.draw(false, reserve);
        assertFalse(wall.canDraw(reserve));
        assertThrows(IllegalStateException.class, () -> wall.draw(true, reserve));
        assertThrows(IllegalStateException.class, () -> wall.draw(false, reserve));
    }

    private Round waiting(Tile... draws) {
        var r = fixture(NEAR, List.of(), shortWall(draws));
        play(r, 0); // seat 3 draws second two of dots
        play(r, 15); // discard five of dots, waiting for nine of characters
        play(r, 16);
        play(r, 16);
        return r;
    }

    @Test void lastPlayableDrawCanWin() {
        var r = waiting(TONG2, TONG3, TONG4, TONG6, WAN9);
        play(r, 16);
        assertEquals(r.reserve(), r.wall().size());
        assertEquals(Win.SELF_DRAW, r.selfWin().orElseThrow());
        assertTrue(r.declareSelfWin(3, r.revision()));
        assertEquals(WON, r.phase());
        assertFalse(r.declareSelfWin(3, r.revision()));
    }

    @Test void lastDiscardCanWinBeforeExhaustion() {
        var r = waiting(TONG2, TONG3, TONG4, WAN9);
        assertTrue(r.discard(0, 16, r.revision()));
        assertTrue(r.lastDiscard());
        assertEquals(Win.DISCARD, r.discardWin(3).orElseThrow());
        assertTrue(r.resolveWins(Set.of(3), r.revision()));
        assertEquals(WON, r.phase());
        assertEquals(3, r.winner().orElseThrow().seat());
        assertEquals(WAN9, r.hand(3).getLast());
        assertEquals(List.of(WAN1), r.river(0));
        assertFalse(r.resolveWins(Set.of(3), r.revision()));
    }

    private Round competing(boolean goldPair) {
        var dealer = new ArrayList<>(MIXED);
        dealer.add(TONG3);
        var second = new ArrayList<>(NEAR);
        if (goldPair) second.set(13, TONG9);
        var pung = new ArrayList<>(MIXED);
        pung.set(0, WAN9);
        pung.set(1, WAN9);
        var r = new Round(new Opening(0, List.of(dealer, pung, second, NEAR),
                List.of(List.of(), List.of(), List.of(), List.of()),
                plusGold(shortWall(TONG2, goldPair ? WAN8 : TONG2, TONG6, WAN9,
                        TONG7, goldPair ? TONG9 : TONG7, TONG6, WAN9, TONG8))));
        play(r, 0);
        play(r, 15);
        play(r, goldPair ? 14 : 15);
        play(r, 16);
        assertTrue(r.discard(0, 16, r.revision()));
        assertTrue(r.discardWin(3).isPresent());
        int old = r.revision();
        assertTrue(r.resolveWins(Set.of(), old));
        play(r, 16);
        play(r, goldPair ? 14 : 16);
        play(r, 16);
        assertTrue(r.discard(0, 16, r.revision()));
        assertFalse(r.resolveWins(Set.of(3), old));
        assertEquals(Win.DISCARD, r.discardWin(3).orElseThrow());
        assertEquals(goldPair ? Win.GOLD_PAIR : Win.DISCARD, r.discardWin(2).orElseThrow());
        return r;
    }

    private List<Tile> plusGold(Tile[] tiles) {
        var wall = new ArrayList<>(List.of(tiles));
        wall.add(TONG9);
        return wall;
    }

    @Test void passExpiresAndGoldPairBeatsCloserSeatRegardlessOfArrival() {
        for (var order : List.of(List.of(2, 3), List.of(3, 2))) {
            for (boolean goldPair : List.of(true, false)) {
                var r = competing(goldPair);
                var batch = new java.util.LinkedHashMap<Integer, Round.Response>();
                batch.put(1, Round.Response.PUNG);
                for (int seat : order) batch.put(seat, Round.Response.WIN);
                assertTrue(r.resolve(batch, r.revision()));
                assertTrue(r.melds(1).isEmpty());
                assertEquals(goldPair ? 2 : 3, r.winner().orElseThrow().seat());
            }
        }
    }

    @Test void fullDeckRoundsTerminateAndConserveEveryTile() {
        int won = 0;
        for (int seed = 0; seed < 1000; seed++) {
            var r = new Round(Opening.deal(seed % 4, shuffled(seed)));
            if (r.phase() == WON) {
                won++;
                assertFalse(r.discard(r.turn(), 0, 0));
            } else {
                while (r.phase() == DISCARD) {
                    var hand = r.hand(r.turn());
                    assertEquals(17, hand.size());
                    int i = 0;
                    while (hand.get(i) == r.gold()) i++;
                    play(r, i);
                    assertTrue(r.revision() <= 126);
                }
                assertEquals(EXHAUSTED, r.phase());
                assertTrue(r.wall().size() <= r.reserve());
                assertEquals(r.gold(), r.wall().getLast());
            }
            assertEquals(r.wall().size(), r.wallSize());
            var all = new ArrayList<>(r.wall());
            r.openingWin().flatMap(OpeningWin::exchanged).ifPresent(all::add);
            for (int seat = 0; seat < 4; seat++) {
                all.addAll(r.hand(seat));
                all.addAll(r.flowers(seat));
                all.addAll(r.river(seat));
            }
            Collections.sort(all);
            assertEquals(deck(), all);
        }
        assertTrue(won > 0 && won < 1000);
    }
}
