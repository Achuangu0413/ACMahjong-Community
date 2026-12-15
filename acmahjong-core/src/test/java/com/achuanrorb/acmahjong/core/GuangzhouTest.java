package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.GuangzhouHand.Pattern.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static com.achuanrorb.acmahjong.core.GuangzhouScore.Source.*;

class GuangzhouTest {
    private static final List<Tile> WAIT = List.of(WAN1,WAN2,WAN3,TONG1,TONG2,TONG3,TIAO1,TIAO2,TIAO3,WAN4,WAN5,WAN6,RED);
    private static final List<Tile> ORPHAN = List.of(WAN1,WAN9,TONG1,TONG9,TIAO1,TIAO9,EAST,SOUTH,WEST,NORTH,WHITE,GREEN,RED);
    private static final List<List<Meld>> EMPTY = List.of(List.of(),List.of(),List.of(),List.of());
    private static GuangzhouHand.Pattern pattern(Tile... tiles) {
        return GuangzhouHand.best(List.of(tiles), List.of()).orElseThrow();
    }
    @Test void highestScoringShapeAndHonors() {
        assertEquals(CHICKEN, pattern(WAN1,WAN2,WAN3,TIAO1,TIAO2,TIAO3,TONG1,TONG2,TONG3,RED,RED,RED,EAST,EAST));
        assertEquals(FLAT, GuangzhouHand.best(FixedWall.plus(WAIT,RED),List.of()).orElseThrow());
        assertEquals(PURE_TRIPLETS, pattern(WAN1,WAN1,WAN1,WAN2,WAN2,WAN2,WAN3,WAN3,WAN3,WAN4,WAN4,WAN4,WAN5,WAN5));
        assertEquals(MIXED_TRIPLETS, pattern(WAN1,WAN1,WAN1,WAN2,WAN2,WAN2,WAN3,WAN3,WAN3,RED,RED,RED,EAST,EAST));
        assertEquals(DRAGONS, pattern(RED,RED,RED,WHITE,WHITE,WHITE,GREEN,GREEN,GREEN,TONG2,TONG3,TONG4,WAN1,WAN1));
        assertEquals(SMALL_WINDS, pattern(EAST,EAST,EAST,WEST,WEST,WEST,NORTH,NORTH,NORTH,SOUTH,SOUTH,TIAO3,TIAO4,TIAO5));
        assertEquals(NINE_GATES, pattern(WAN1,WAN1,WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,WAN7,WAN8,WAN9,WAN9,WAN9,WAN5));
    }
    @Test void thirteenUniqueAndSingleMissingOrphan() {
        assertEquals(13,GuangzhouHand.waits(ORPHAN,List.of()).size());
        for (Tile t : ORPHAN) assertEquals(ORPHANS,GuangzhouHand.best(FixedWall.plus(ORPHAN,t),List.of()).orElseThrow());
        var shortHand = new ArrayList<>(ORPHAN);
        shortHand.set(0,WHITE);
        assertEquals(List.of(WAN1),GuangzhouHand.waits(shortHand,List.of()));
    }
    @Test void fixedPayoutsAndNextDealer() {
        assertEquals(List.of(-2,6,-2,-2), GuangzhouScore.settle(0,1,DRAW,Map.of(1,FLAT),EMPTY).deltas());
        assertEquals(List.of(-16,0,16,0), GuangzhouScore.settle(0,0,ROB_KONG,Map.of(2,PURE),EMPTY).deltas());
        assertEquals(List.of(6,-2,-2,-2), GuangzhouScore.settle(0,0,REPLACEMENT,Map.of(0,CHICKEN),EMPTY).deltas());
        var doubleWin = GuangzhouScore.settle(1,0,DISCARD,Map.of(2,CHICKEN,3,TRIPLETS),EMPTY);
        assertEquals(List.of(-5,0,1,4),doubleWin.deltas());
        assertEquals(0,doubleWin.nextDealer());
        assertEquals(3,GuangzhouScore.settle(1,0,DISCARD,Map.of(3,TRIPLETS),EMPTY).nextDealer());
        var kongs = List.of(new Meld(Meld.Kind.CONCEALED_KONG,Collections.nCopies(4,RED),0),
                new Meld(Meld.Kind.ADDED_KONG,Collections.nCopies(4,WHITE),1),
                new Meld(Meld.Kind.OPEN_KONG,Collections.nCopies(4,WEST),2));
        var draw = GuangzhouScore.settle(1,0,EXHAUSTED,Map.of(),List.of(kongs,List.of(),List.of(),List.of()));
        assertEquals(List.of(12,-3,-6,-3),draw.deltas());
        assertEquals(1,draw.nextDealer());
    }
    private GuangzhouRound fixed(List<Tile> dealer, List<Tile> next, List<Tile> across, Tile... draws) {
        var rest = new ArrayList<>(ThirteenTileHand.DECK);
        var hands = new ArrayList<List<Tile>>();
        for (var hand : List.of(dealer,List.<Tile>of(),across,next)) {
            hands.add(new ArrayList<>(hand));
            for (var t : hand) assertTrue(rest.remove(t));
        }
        for (var t : draws) assertTrue(rest.remove(t));
        for (int s=0;s<4;s++) while (hands.get(s).size() < (s==0?14:13)) hands.get(s).add(rest.removeFirst());
        rest.addAll(0,List.of(draws));
        return new GuangzhouRound(new ThirteenTileDeal(0,hands,rest));
    }
    private void conserved(GuangzhouRound r) {
        assertEquals(r.wall().size(), r.wallSize());
        var all = new ArrayList<>(r.wall());
        for (int s=0;s<4;s++) {
            all.addAll(r.hand(s)); all.addAll(r.river(s));
            for (var m:r.melds(s)) all.addAll(m.tiles());
        }
        all.sort(null);
        assertEquals(ThirteenTileHand.DECK,all);
    }
    @Test void firstDiscardMultiWinAndStaleActions() {
        var r = fixed(List.of(RED),WAIT,WAIT);
        assertEquals(3,r.waitCounts(3,null).get(RED));
        assertTrue(r.discard(0,0,0));
        assertEquals(2,r.waitCounts(3,null).get(RED));
        assertFalse(r.resolve(Map.of(3,WIN,2,OPEN_KONG),1));
        assertTrue(r.resolve(Map.of(3,WIN,2,WIN),1));
        assertEquals(List.of(-64,0,32,32),r.result().orElseThrow().deltas());
        assertFalse(r.resolve(Map.of(3,WIN),1));
        assertTrue(r.waitCounts(3,null).isEmpty());
        conserved(r);
    }
    @Test void heavenAndConcealedReplacement() {
        var r = fixed(FixedWall.plus(WAIT,RED),List.of(),List.of());
        assertTrue(r.declareSelfWin(0,0));
        assertEquals(HEAVEN,r.result().orElseThrow().winners().get(0));
        assertEquals(List.of(96,-32,-32,-32),r.result().orElseThrow().deltas());
        var k = fixed(Collections.nCopies(4,EAST),List.of(),List.of());
        Tile last = k.wall().getLast();
        assertTrue(k.declareKong(0,EAST,0));
        assertEquals(last,k.hand(0).getLast());
        assertEquals(82,k.wall().size());
        conserved(k);
    }
    @Test void honorChowForbiddenAndPungBeatsChow() {
        var h = fixed(List.of(EAST),List.of(SOUTH,WEST),List.of());
        assertTrue(h.discard(0,0,0));
        assertFalse(h.canRespond(3,CHOW_LOW));
        var r = fixed(List.of(TONG5),List.of(TONG4,TONG6),List.of(TONG5,TONG5));
        assertTrue(r.discard(0,0,0));
        assertTrue(r.resolve(Map.of(3,CHOW_MIDDLE,2,PUNG),1));
        assertEquals(2,r.turn());
        assertTrue(r.river(0).isEmpty());
        assertTrue(r.selfWin().isEmpty());
        conserved(r);
    }
    @Test void upgradingKongMayBeRobbedOrCompleted() {
        for (boolean rob : List.of(true,false)) {
            var waiting = List.of(WAN1,WAN2,WAN3,TIAO1,TIAO2,TIAO3,WAN4,WAN5,WAN6,TONG4,TONG6,EAST,EAST);
            var r = fixed(List.of(TONG5),List.of(TONG5,TONG5),waiting,RED,GREEN,WHITE,TONG5);
            assertTrue(r.discard(0,0,0));
            assertTrue(r.resolve(Map.of(3,PUNG),1));
            for (int i=0;i<4;i++) {
                assertTrue(r.discard(r.turn(),r.hand(r.turn()).size()-1,r.revision()));
                assertTrue(r.resolve(Map.of(),r.revision()));
            }
            assertTrue(r.declareKong(3,TONG5,r.revision()));
            assertEquals(0,r.waitCounts(2,null).get(TONG5));
            assertTrue(r.resolve(rob?Map.of(2,WIN):Map.of(),r.revision()));
            assertEquals(rob?Meld.Kind.PUNG:Meld.Kind.ADDED_KONG,r.melds(3).getFirst().kind());
            if (rob) assertEquals(List.of(0,0,4,-4),r.result().orElseThrow().deltas());
            conserved(r);
        }
    }
    @Test void wholeWallAndLastDiscard() {
        var r = fixed(List.of(),List.of(),List.of());
        for (int i=0;i<84;i++) {
            assertTrue(r.discard(r.turn(),0,r.revision()));
            assertTrue(r.resolve(Map.of(),r.revision()));
        }
        assertEquals(EXHAUSTED,r.result().orElseThrow().source());
        assertEquals(List.of(0,0,0,0),r.result().orElseThrow().deltas());
        conserved(r);
    }
}
