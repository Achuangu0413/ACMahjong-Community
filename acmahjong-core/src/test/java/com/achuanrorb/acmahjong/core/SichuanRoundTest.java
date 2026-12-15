package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;
import static com.achuanrorb.acmahjong.core.SichuanRules.Suit.*;
import static com.achuanrorb.acmahjong.core.SichuanRound.Source.*;

class SichuanRoundTest {
    private static final List<Tile> WAIT=List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,TONG1,TONG2,TONG3,TONG4,TONG5,TONG6,WAN9);
    private static final List<Tile> RUN=List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,TONG1,TONG2,TONG3,TONG4,TONG4,WAN7,WAN8);

    private SichuanRound fixture(List<List<Tile>> rows,List<Tile> draws,Tile last) {
        var wall=new ArrayList<>(SichuanRules.DECK);
        var hands=new ArrayList<List<Tile>>();
        for (var row:rows) {
            for (Tile t:row) assertTrue(wall.remove(t),t.name());
            hands.add(new ArrayList<>(row));
        }
        for (var t:draws) assertTrue(wall.remove(t));
        assertTrue(wall.remove(last));
        for (int i=0;i<4;i++) while (hands.get(i).size()<(i==0?14:13)) hands.get(i).add(wall.removeFirst());
        wall.addAll(0,draws);
        wall.add(last);
        var deal=new SichuanRules.Deal(SichuanRules.BLOOD_BATTLE,0,hands,wall);
        return new SichuanRound(new SichuanOpening.Ready(deal,SichuanOpening.Direction.NEXT,List.of(TIAO,TIAO,TIAO,TIAO)));
    }
    private static void conserved(SichuanRound r) {
        assertEquals(r.wall().size(), r.wallSize());
        var all=new ArrayList<>(r.wall());
        all.addAll(r.setAside());
        for (int i=0;i<4;i++) {
            all.addAll(r.hand(i));
            all.addAll(r.river(i));
            for (var group:r.melds(i)) all.addAll(group.tiles());
        }
        all.sort(null);
        assertEquals(SichuanRules.DECK,all);
    }
    private static void drop(SichuanRound r,Tile tile) {
        assertTrue(r.discard(r.turn(),r.hand(r.turn()).indexOf(tile),r.revision()));
    }
    @Test void tripleWinConsumesOneDiscardAndFinishes() {
        var r=fixture(List.of(List.of(WAN9),WAIT,WAIT,WAIT),List.of(),TIAO1);
        drop(r,WAN9);
        assertFalse(r.resolve(Map.of(1,WIN,2,CHOW_HIGH),1));
        assertEquals(1,r.revision());
        assertTrue(r.resolveWins(Set.of(1,2,3),1));
        assertEquals(WON,r.phase());
        assertEquals(Set.of(0),r.active());
        assertEquals(List.of(3,2,1),r.wins().stream().map(SichuanRound.Win::seat).toList());
        assertTrue(r.wins().stream().allMatch(w -> w.source()==DISCARD_WIN && w.active().size()==4));
        assertFalse(r.resolveWins(Set.of(1,2,3),1));
        assertEquals(55,r.wall().size());
        conserved(r);
    }
    @Test void selfWinThenDoubleWinSkipsRetiredSeat() {
        var full=new ArrayList<>(WAIT);
        full.subList(9,12).clear();
        full.addAll(List.of(TONG6,TONG7,TONG8,WAN9));
        var r=fixture(List.of(full,RUN,RUN,List.of(WAN9)),List.of(TONG9),TIAO1);
        assertTrue(r.declareSelfWin(0,0));
        assertEquals(3,r.turn());
        assertEquals(DRAW,r.wins().getFirst().source());
        assertFalse(r.declareSelfWin(0,0));
        drop(r,WAN9);
        assertFalse(r.canRespond(0,WIN));
        assertTrue(r.resolveWins(Set.of(1,2),r.revision()));
        assertEquals(WON,r.phase());
        assertEquals(Set.of(3),r.active());
        assertEquals(3,r.wins().getLast().active().size());
        conserved(r);
    }
    @Test void missingSuitAndNoChow() {
        var r=fixture(List.of(List.of(TIAO2,WAN1),List.of(),List.of(),List.of(TIAO2,TIAO2,TIAO1,TIAO3)),List.of(),TIAO1);
        assertFalse(r.discard(0,1,0));
        assertTrue(r.visibleWaits(0,WAN1).isEmpty());
        drop(r,TIAO2);
        assertFalse(r.canRespond(3,PUNG));
        assertFalse(r.canRespond(3,CHOW_MIDDLE));
        assertTrue(r.resolve(Map.of(),1));
        assertEquals(3,r.turn());
        conserved(r);
    }
    @Test void concealedKongReplacementCanWin() {
        var row=List.of(WAN1,WAN1,WAN1,WAN1,WAN4,WAN5,WAN6,TONG1,TONG2,TONG3,TONG4,TONG5,TONG6,WAN9);
        var r=fixture(List.of(row,List.of(),List.of(),List.of()),List.of(),WAN9);
        assertTrue(r.declareKong(0,WAN1,0));
        assertEquals(Meld.Kind.CONCEALED_KONG,r.kongs().getFirst().meld().kind());
        assertTrue(r.declareSelfWin(0,1));
        assertEquals(REPLACEMENT,r.wins().getFirst().source());
        assertEquals(3,r.turn());
        conserved(r);
    }
    @Test void openKongDiscardWinAndPriority() {
        var r=fixture(List.of(List.of(TONG9),WAIT,List.of(),List.of(TONG9,TONG9,TONG9,WAN9)),List.of(),TIAO1);
        drop(r,TONG9);
        assertTrue(r.resolve(Map.of(3,OPEN_KONG),1));
        assertEquals(0,r.kongs().getFirst().meld().fromSeat());
        drop(r,TIAO1);
        assertTrue(r.resolve(Map.of(),r.revision()));
        conserved(r);
        r=fixture(List.of(List.of(TONG9),WAIT,List.of(),List.of(TONG9,TONG9,TONG9,WAN9)),List.of(),TONG8);
        drop(r,TONG9);
        assertTrue(r.resolve(Map.of(3,OPEN_KONG),1));
        drop(r,WAN9);
        assertTrue(r.resolveWins(Set.of(1),r.revision()));
        assertEquals(AFTER_KONG,r.wins().getFirst().source());
        assertEquals(0,r.turn());
        conserved(r);
    }
    @Test void pungLosesToWin() {
        var r=fixture(List.of(List.of(WAN9),RUN,List.of(),List.of(WAN9,WAN9)),List.of(),TIAO1);
        drop(r,WAN9);
        assertTrue(r.resolve(Map.of(3,PUNG,1,WIN),1));
        assertTrue(r.melds(3).isEmpty());
        assertEquals(0,r.turn());
        assertFalse(r.active().contains(1));
        conserved(r);
    }
    @Test void robAddedKongOrPass() {
        for (boolean rob:List.of(true,false)) {
            var r=fixture(List.of(List.of(WAN9),RUN,RUN,List.of(WAN9,WAN9,TONG9)),List.of(TIAO3,TIAO4,TIAO5,WAN9),TIAO9);
            drop(r,WAN9);
            assertTrue(r.resolve(Map.of(3,PUNG),1));
            assertFalse(r.hasDrawnTile());
            drop(r,TONG9);
            for (Tile t:List.of(TIAO3,TIAO4,TIAO5)) {
                assertTrue(r.resolve(Map.of(),r.revision()));
                drop(r,t);
            }
            assertTrue(r.resolve(Map.of(),r.revision()));
            assertTrue(r.declareKong(3,WAN9,r.revision()));
            assertEquals(ROB_KONG,r.phase());
            assertTrue(r.kongs().isEmpty());
            assertFalse(r.canRespond(2,PUNG));
            assertTrue(r.resolveWins(rob?Set.of(1,2):Set.of(),r.revision()));
            assertEquals(rob?Meld.Kind.PUNG:Meld.Kind.ADDED_KONG,r.melds(3).getFirst().kind());
            assertEquals(rob?0:1,r.kongs().size());
            if (rob) {
                assertEquals(2,r.wins().size());
                assertEquals(ROBBED,r.wins().getFirst().source());
                assertEquals(0,r.turn());
            } else assertEquals(TIAO9,r.hand(3).getLast());
            conserved(r);
        }
    }
    @Test void onlyVoluntaryPassBlocksClaimsUntilOwnDraw() {
        for (boolean timeout:List.of(true,false)) {
            var r=fixture(List.of(List.of(WAN9),RUN,List.of(),List.of(WAN9)),List.of(TONG7,TONG8,WAN9),TIAO9);
            drop(r,WAN9);
            assertTrue(r.canRespond(1,WIN));
            assertTrue(r.resolve(Map.of(),1,timeout?Set.of(1):Set.of()));
            drop(r,WAN9);
            assertEquals(timeout,r.canRespond(1,WIN));
            assertTrue(r.visibleWaits(1,null).stream().allMatch(w -> w.win().discard()==timeout));
            assertTrue(r.resolve(Map.of(),r.revision()));
            drop(r,TONG8);
            assertTrue(r.resolve(Map.of(),r.revision()));
            assertTrue(r.selfWin().isPresent());
            drop(r,WAN9);
            assertTrue(r.visibleWaits(1,null).stream().anyMatch(w -> w.win().discard()));
        }
    }
    @Test void passedWinDoesNotBlockPung() {
        var waiting=List.of(WAN1,WAN2,WAN3,TONG1,TONG2,TONG3,TONG4,TONG5,TONG6,WAN9,WAN9,TONG9,TONG9);
        var r=fixture(List.of(List.of(TONG9),waiting,List.of(),List.of(WAN9)),List.of(TONG7),TIAO9);
        drop(r,TONG9);
        assertTrue(r.canRespond(1,WIN));
        assertTrue(r.resolve(Map.of(),r.revision()));
        drop(r,WAN9);
        assertFalse(r.canRespond(1,WIN));
        assertTrue(r.canRespond(1,PUNG));
    }

    @Test void bloodFlowCanWinRepeatedlyFromOneWait() {
        var first=fixture(List.of(List.of(WAN9),RUN,RUN,List.of(WAN9)),List.of(TONG7,WAN9,TONG8,TONG9),TIAO9);
        var deal=new SichuanRules.Deal(SichuanRules.BLOOD_FLOW,0,List.of(first.hand(0),first.hand(1),first.hand(2),first.hand(3)),first.wall());
        var r=new SichuanRound(new SichuanOpening.Ready(deal,SichuanOpening.Direction.NEXT,List.of(TIAO,TIAO,TIAO,TIAO)));
        for (int i=0;i<2;i++) {
            drop(r,WAN9);
            assertTrue(r.resolveWins(Set.of(1,2),r.revision()));
            assertEquals(i+1,r.winCount(1));
            assertEquals(i+1,r.winCount(2));
            assertEquals(4,r.active().size());
            conserved(r);
        }
        assertEquals(2,r.turn());
        assertTrue(r.declareSelfWin(2,r.revision()));
        assertEquals(RUN,r.hand(2));
        assertEquals(3,r.winCount(2));
        assertEquals(List.of(WAN9),r.setAside());
        assertEquals(1,r.turn());
        assertFalse(r.discard(1,0,r.revision()));
        assertTrue(r.discard(1,13,r.revision()));
        assertFalse(r.canRespond(2,PUNG));
        assertTrue(r.resolve(Map.of(),r.revision()));
        conserved(r);
    }
    @Test void fullOpeningAndWallExhaustion() {
        for (int seed=0;seed<100;seed++) {
            var opening=SichuanOpening.start(SichuanRules.BLOOD_BATTLE,seed%4,seed);
            for (int stage=0;stage<2;stage++) for (int seat=0;seat<4;seat++) opening.automatic(seat,opening.view(seat));
            var r=new SichuanRound(opening.ready());
            for (int i=0;i<56;i++) {
                int index=0;
                while (index<r.hand(r.turn()).size() && !r.legalDiscard(r.turn(),index)) index++;
                assertTrue(r.discard(r.turn(),index,r.revision()));
                assertTrue(r.resolve(Map.of(),r.revision()));
            }
            assertEquals(EXHAUSTED,r.phase());
            assertFalse(r.discard(r.turn(),0,r.revision()));
            conserved(r);
        }
    }
}
