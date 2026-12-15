package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class MeldTest {
    private static final List<Tile> BASE = List.of(WAN1, WAN2, WAN4, WAN5, WAN7, WAN8,
            TIAO1, TIAO2, TIAO4, TIAO5, TIAO7, TIAO8, TONG1, TONG4, TONG5, TONG7);
    private static final List<Tile> NEAR = List.of(WAN1, WAN2, WAN3, WAN4, WAN5, WAN6,
            TIAO1, TIAO2, TIAO3, TIAO4, TIAO5, TIAO6, WAN7, WAN8, TONG2, TONG5);

    private static List<Tile> row(int size, Tile... extra) {
        var tiles = new ArrayList<>(BASE.subList(0, size - extra.length));
        tiles.addAll(List.of(extra));
        return tiles;
    }

    private static Round fixture(List<Tile> dealer, List<Tile> next, List<Tile> across, Tile... live) {
        var wall = new ArrayList<>(List.of(live));
        wall.addAll(0, Collections.nCopies(17, TIAO9));
        wall.add(TONG9);
        return new Round(new Opening(0, List.of(dealer, BASE, across, next),
                List.of(List.of(), List.of(), List.of(), List.of()), wall));
    }

    private void pass(Round r, int index) {
        assertTrue(r.discard(r.turn(), index, r.revision()));
        assertTrue(r.resolve(Map.of(), r.revision()));
    }

    @Test void chowRequiresNextSeatSameSuitNoGoldAndValidBatch() {
        var r = fixture(row(17, WAN9), BASE, BASE, TONG1);
        assertTrue(r.discard(0, 16, 0));
        assertFalse(r.canRespond(2, CHOW_HIGH));
        assertFalse(r.canRespond(3, CHOW_LOW));
        assertFalse(r.resolve(Map.of(3, CHOW_HIGH, 1, PUNG), 1));
        assertEquals(1, r.revision());
        assertTrue(r.resolve(Map.of(3, CHOW_HIGH), 1));
        assertTrue(r.river(0).isEmpty());
        assertEquals(List.of(WAN7, WAN8, WAN9), r.melds(3).getFirst().tiles());
        assertEquals(14, r.hand(3).size());
        assertEquals(3, r.turn());
        assertTrue(r.selfWin().isEmpty());
        var gold = fixture(row(17, TONG8), row(16, TONG7, TONG9), BASE, WAN1);
        assertTrue(gold.discard(0, 16, 0));
        assertFalse(gold.canRespond(3, CHOW_MIDDLE));
    }

    @Test void pungAndOpenKongBeatChowButNeedLiveTiles() {
        for (var action : List.of(PUNG, OPEN_KONG)) {
            var r = fixture(row(17, WAN9), BASE, row(16, WAN9, WAN9, WAN9), WAN1, TONG8);
            assertTrue(r.discard(0, 16, 0));
            assertTrue(r.resolve(Map.of(3, CHOW_HIGH, 2, action), 1));
            assertEquals(2, r.turn());
            assertTrue(r.melds(3).isEmpty());
            assertEquals(14, r.hand(2).size());
            assertEquals(action == PUNG ? 18 : 19, r.reserve());
            if (action == OPEN_KONG) assertEquals(TONG8, r.hand(2).getLast());
        }
        for (int live = 0; live < 2; live++) {
            var r = fixture(row(17, WAN9), BASE, row(16, WAN9, WAN9, WAN9),
                    live == 0 ? new Tile[0] : new Tile[]{TONG8});
            assertTrue(r.discard(0, 16, 0));
            assertFalse(r.canRespond(2, OPEN_KONG));
            assertEquals(live == 1, r.canRespond(2, PUNG));
            assertEquals(live == 1, r.canRespond(3, CHOW_HIGH));
        }
    }

    @Test void acceptanceEightWithActualKongsAndFourEast() {
        var dealer = row(17, TONG3, TONG3, TONG3, TONG3, TONG6);
        var next = row(16, TONG6, TONG6, TONG6);
        var blocked = fixture(dealer, next, BASE, WAN1, WAN2);
        assertFalse(blocked.declareKong(0, TONG3, 0));
        assertEquals(17, blocked.hand(0).size());
        var r = fixture(dealer, next, BASE, WAN1, WAN2, WAN3, WAN4, WAN5,
                TONG8, EAST, EAST, EAST, EAST, TONG2);
        assertTrue(r.declareKong(0, TONG3, 0));
        assertEquals(20, r.reserve());
        assertEquals(DISCARD, r.phase());
        assertTrue(r.discard(0, r.hand(0).indexOf(TONG6), 1));
        assertTrue(r.resolve(Map.of(3, OPEN_KONG), 2));
        assertEquals(23, r.wall().size());
        assertEquals(23, r.reserve());
        assertEquals(TONG8, r.hand(3).getLast());
        assertEquals(4, r.flowers(3).size());
        pass(r, 13);
        assertEquals(EXHAUSTED, r.phase());
        assertEquals(List.of(0, 0, 0, 0), Settlement.calculate(r, 0).deltas());
    }

    // A legal 144-tile wall: seat 3 pungs, seat 2 prepares a wait, then 3 draws the fourth nine.
    private Round upgrade() {
        var order = new ArrayList<Tile>();
        for (int i = 0; i < 16; i += 4) {
            for (var hand : List.of(BASE, row(16, WAN9, WAN9), NEAR, BASE))
                order.addAll(hand.subList(i, i + 4));
        }
        order.addAll(List.of(WAN9, TONG2, TONG3, TONG6, WAN9));
        var rest = new ArrayList<>(deck());
        for (Tile tile : order) assertTrue(rest.remove(tile));
        for (Tile tile : List.of(TONG8, WHITE, TONG9)) assertTrue(rest.remove(tile));
        order.addAll(rest);
        order.addAll(List.of(TONG8, WHITE, TONG9));
        var r = new Round(Opening.deal(0, order));
        assertTrue(r.discard(0, 16, 0));
        assertTrue(r.resolve(Map.of(3, PUNG), 1));
        pass(r, 0);
        pass(r, 15);
        pass(r, 16);
        pass(r, 16);
        assertTrue(r.declareKong(3, WAN9, r.revision()));
        assertEquals(ROB_KONG, r.phase());
        assertFalse(r.canRespond(2, CHOW_HIGH));
        assertEquals(18, r.reserve());
        return r;
    }

    @Test void previewUsesOnlyVisibleTilesAndSurvivesDiscard() {
        for (Tile hidden : List.of(WAN9, TONG3)) {
            var order = new ArrayList<>(FixedWall.order(row(17, WAN9), NEAR,
                    row(16, WAN9, WAN9, hidden), BASE));
            Collections.swap(order, 65, 65 + order.subList(65, order.size()).indexOf(TONG2));
            var r = new Round(Opening.deal(0, order));
            pass(r, 16);
            assertTrue(r.visibleWaits(3, null).isEmpty());
            assertTrue(r.visibleWaits(3, TONG9).isEmpty());
            var preview = r.visibleWaits(3, TONG5);
            assertEquals(List.of(new Round.WaitCount(new MahjongRules.Wait(WAN3,true,true),3),
                    new Round.WaitCount(new MahjongRules.Wait(WAN6,true,true),3),
                    new Round.WaitCount(new MahjongRules.Wait(WAN9,true,true),3),
                    new Round.WaitCount(new MahjongRules.Wait(TONG9,true,false),3)),preview);
            assertTrue(r.discard(3, 15, r.revision()));
            assertEquals(preview, r.visibleWaits(3, null));
        }
    }

    @Test void pendingAndCompletedKongCountExactlyFour() {
        var r = upgrade();
        var waits = r.visibleWaits(2, null);
        assertTrue(waits.contains(new Round.WaitCount(new MahjongRules.Wait(WAN9,true,true),0)));
        assertTrue(r.visibleWaits(3, null).isEmpty());
        assertTrue(r.resolve(Map.of(), r.revision()));
        assertEquals(waits, r.visibleWaits(2, null));
    }

    @Test void robbedUpgradeRetainsPungWithoutReplacement() {
        var r = upgrade();
        var wall = r.wall();
        assertTrue(r.resolve(Map.of(2, WIN), r.revision()));
        assertEquals(WON, r.phase());
        assertEquals(HandEvaluator.Source.DISCARD, r.winner().orElseThrow().source());
        assertEquals(WAN9, r.hand(2).getLast());
        assertFalse(r.hand(3).contains(WAN9));
        assertEquals(Meld.Kind.PUNG, r.melds(3).getFirst().kind());
        assertEquals(18, r.reserve());
        assertEquals(wall, r.wall());
        assertFalse(r.resolve(Map.of(), r.revision()));
        conserved(r);
    }

    @Test void unopposedUpgradeCommitsOnceAndReplacesFromTail() {
        var r = upgrade();
        int event = r.revision();
        assertTrue(r.resolve(Map.of(), event));
        assertFalse(r.resolve(Map.of(), event));
        assertEquals(Meld.Kind.ADDED_KONG, r.melds(3).getFirst().kind());
        assertEquals(0, r.melds(3).getFirst().fromSeat());
        assertEquals(19, r.reserve());
        assertEquals(List.of(WHITE), r.flowers(3));
        assertEquals(TONG8, r.hand(3).getLast());
        assertEquals(14, r.hand(3).size());
        conserved(r);
    }

    @Test void chowCountsTowardSelfDrawAndDiscardWin() {
        for (boolean self : List.of(true, false)) {
            var wall = new ArrayList<>(List.of(TONG6, TONG3, self ? TONG4 : TONG2, TONG2));
            wall.addAll(Collections.nCopies(17, TIAO9));
            wall.add(TONG9);
            var r = new Round(new Opening(0, List.of(row(17, WAN9), BASE, BASE, NEAR),
                    List.of(List.of(), List.of(), List.of(), List.of()), wall));
            assertTrue(r.discard(0, 16, 0));
            assertTrue(r.resolve(Map.of(3, CHOW_HIGH), 1));
            pass(r, r.hand(3).indexOf(TONG5));
            pass(r, 16);
            pass(r, 16);
            assertTrue(r.discard(0, 16, r.revision()));
            if (self) {
                assertTrue(r.resolve(Map.of(), r.revision()));
                assertTrue(r.declareSelfWin(3, r.revision()));
            } else {
                assertTrue(r.resolve(Map.of(3, WIN), r.revision()));
            }
            assertEquals(3, r.winner().orElseThrow().seat());
            assertEquals(14, r.hand(3).size());
        }
    }

    @Test void finalChowCannotStrandOnlyGoldInHand() {
        var next = List.of(WAN1, WAN2, WAN4, WAN5, TIAO1, TIAO2, TIAO4, TIAO5,
                WAN7, WAN8, TONG9, TONG9, TONG1, TONG4, TONG5, TONG7);
        var wall = new ArrayList<Tile>();
        for (Tile offer : List.of(WAN6, TIAO3, TIAO6, WAN9))
            wall.addAll(List.of(TONG2, TONG3, offer));
        wall.addAll(Collections.nCopies(18, TIAO9));
        wall.add(TONG9);
        var r = new Round(new Opening(0, List.of(row(17, WAN3), BASE, BASE, next),
                List.of(List.of(), List.of(), List.of(), List.of()), wall));
        assertTrue(r.discard(0, 16, 0));
        for (Tile discard : List.of(TONG1, TONG4, TONG5, TONG7)) {
            assertTrue(r.resolve(Map.of(3, CHOW_HIGH), r.revision()));
            pass(r, r.hand(3).indexOf(discard));
            pass(r, 16);
            pass(r, 16);
            assertTrue(r.discard(0, 16, r.revision()));
        }
        assertFalse(r.canRespond(3, CHOW_HIGH));
        assertTrue(r.canRespond(3, WIN));
    }

    private void conserved(Round r) {
        var tiles = new ArrayList<>(r.wall());
        for (int seat = 0; seat < 4; seat++) {
            tiles.addAll(r.hand(seat));
            tiles.addAll(r.flowers(seat));
            tiles.addAll(r.river(seat));
            for (var meld : r.melds(seat)) tiles.addAll(meld.tiles());
        }
        Collections.sort(tiles);
        assertEquals(deck(), tiles);
    }
}
