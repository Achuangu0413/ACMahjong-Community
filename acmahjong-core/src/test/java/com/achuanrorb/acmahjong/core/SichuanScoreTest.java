package com.achuanrorb.acmahjong.core;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.SichuanRound.*;
import static com.achuanrorb.acmahjong.core.SichuanRound.Source.*;
import static com.achuanrorb.acmahjong.core.SichuanRules.Suit.*;
import static com.achuanrorb.acmahjong.core.SichuanScore.calculate;

class SichuanScoreTest {
    private static final Set<Integer> ALL=Set.of(0,1,2,3);
    private static final List<Tile> PLAIN=List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,TONG2,TONG3,TONG4,TONG4,TONG5,TONG6,WAN9,WAN9);
    private static SichuanFan.Value value(List<Tile> hand) {
        return SichuanFan.evaluate(hand,List.of(),TIAO,DRAW,false,10);
    }
    @Test void patternsAndUpgrades() {
        assertEquals(0,value(PLAIN).fan());
        assertEquals(1,value(List.of(WAN1,WAN1,WAN1,TONG2,TONG2,TONG2,WAN3,WAN3,WAN3,WAN4,WAN4,WAN4,TONG9,TONG9)).fan());
        assertEquals(3,value(List.of(WAN2,WAN2,WAN2,TONG2,TONG2,TONG2,WAN5,WAN5,WAN5,WAN8,WAN8,WAN8,TONG8,TONG8)).fan());
        assertEquals(2,value(List.of(WAN1,WAN2,WAN3,TONG7,TONG8,TONG9,WAN7,WAN8,WAN9,TONG1,TONG2,TONG3,WAN9,WAN9)).fan());
        var groups=List.of(WAN2,WAN3,TONG1,TONG7).stream().map(t -> new Meld(Meld.Kind.PUNG,Collections.nCopies(3,t),0)).toList();
        assertEquals(2,SichuanFan.evaluate(List.of(WAN9,WAN9),groups,TIAO,DRAW,false,22).fan());
    }
    @Test void sevenPairsRootChargedOnce() {
        var quad=List.of(WAN1,WAN1,WAN1,WAN1,WAN4,WAN4,WAN7,WAN7,TONG1,TONG1,TONG4,TONG4,TONG9,TONG9);
        assertEquals(new SichuanFan.Value(3,"龙七对"),value(quad));
        var ordinary=new ArrayList<>(quad);
        ordinary.set(0,TONG2); ordinary.set(1,TONG2);
        assertEquals(new SichuanFan.Value(2,"七对"),value(ordinary));
        var pure=value(List.of(WAN1,WAN1,WAN2,WAN2,WAN3,WAN3,WAN4,WAN4,WAN5,WAN5,WAN6,WAN6,WAN7,WAN7));
        assertEquals(4,pure.fan());
        assertEquals(8,pure.points());
    }
    @Test void specialSourcesAndLastDraw() {
        for (var source:List.of(REPLACEMENT,AFTER_KONG,ROBBED))
            assertEquals(1,SichuanFan.evaluate(PLAIN,List.of(),TIAO,source,false,22).fan());
        assertEquals(1,SichuanFan.evaluate(PLAIN,List.of(),TIAO,DRAW,true,22).fan());
        assertEquals(8,SichuanFan.evaluate(PLAIN,List.of(),TIAO,DRAW,false,1).points());
        assertEquals(8,SichuanFan.evaluate(PLAIN,List.of(),TIAO,DISCARD_WIN,false,2).points());
    }
    @Test void capBeforeSelfDrawAndRetiredSeatsNeverPay() {
        var first=new Win(1,0,0,WAN9,DRAW,ALL,new SichuanFan.Value(3,"天胡"));
        var next=new Win(5,3,3,TONG9,DRAW,Set.of(1,2,3),new SichuanFan.Value(2,"清一色"));
        var result=calculate(0,List.of(first,next),List.of(),false,Set.of(),Map.of());
        assertEquals(List.of(27,-14,-14,1),result.deltas());
        assertEquals(List.of(0,3),result.winners());
    }
    @Test void splitAndRemainderDoNotRefundTransferredIncome() {
        var k=new Kong(5,0,new Meld(Meld.Kind.ADDED_KONG,Collections.nCopies(4,WAN7),2),ALL);
        var wins=List.of(3,1).stream().map(s -> new Win(7,0,s,WAN9,AFTER_KONG,ALL,new SichuanFan.Value(1,"杠上炮"))).toList();
        var result=calculate(2,wins,List.of(k),true,Set.of(),Map.of(0,0,2,0));
        assertEquals(List.of(-4,2,-1,3),result.deltas());
        assertEquals(0,result.nextDealer());
        assertFalse(result.payments().stream().anyMatch(p -> p.reason().equals("退税")));
    }
    @Test void penaltiesExemptWinnersAndRefundExactPayers() {
        var open=new Kong(6,2,new Meld(Meld.Kind.OPEN_KONG,Collections.nCopies(4,WAN7),0),ALL);
        var concealed=new Kong(9,1,new Meld(Meld.Kind.CONCEALED_KONG,Collections.nCopies(4,WAN8),1),Set.of(1,2,3));
        var score=calculate(0,List.of(),List.of(open,concealed),true,Set.of(1),Map.of(2,0,3,4));
        assertEquals(List.of(8,-24,4,12),score.deltas());
        assertEquals(3,score.payments().stream().filter(p -> p.reason().equals("退税")).count());
        var kept=calculate(0,List.of(),List.of(open,concealed),false,Set.of(),Map.of());
        assertEquals(List.of(-2,4,0,-2),kept.deltas());
    }
    @Test void repeatedWinsPaidIndividuallyButRevealSeatOnce() {
        var wins=List.of(new Win(4,0,1,WAN1,DISCARD_WIN,ALL,new SichuanFan.Value(0,"平胡")),
                new Win(7,1,1,WAN1,DRAW,ALL,new SichuanFan.Value(0,"平胡")));
        var score=calculate(0,wins,List.of(),true,Set.of(),Map.of());
        assertEquals(List.of(-3,7,-2,-2),score.deltas());
        var settlement=new Settlement(0,0,Optional.empty(),Optional.empty(),0,0,0,0,Optional.empty(),Optional.of(score));
        assertEquals(List.of(1),settlement.winningSeats());
        assertEquals(List.of(1,1),score.winners());
    }
    @Test void preparationOwnershipAndOnceOnlySettlement() {
        Match a=new Match(1,2,SichuanMode.BATTLE), b=new Match(1,2,SichuanMode.BATTLE);
        var opening=a.prepare(37);
        assertThrows(IllegalStateException.class,()->b.begin(opening));
        assertThrows(IllegalStateException.class,()->a.begin(opening));
        assertThrows(IllegalStateException.class,()->a.prepare(39));
        for (int stage=0;stage<2;stage++) for (int s=0;s<4;s++) opening.automatic(s,opening.view(s));
        var round=(SichuanRound)a.begin(opening);
        assertEquals(opening.view(1).hand(),round.hand(1));
        assertThrows(IllegalStateException.class,()->a.settle(round));
        while (round.phase()==Round.Phase.DISCARD) {
            int actor=round.turn();
            assertTrue(round.discard(actor,round.hand(actor).indexOf(round.automaticDiscard()),round.revision()));
            assertTrue(round.resolve(Map.of(),round.revision()));
        }
        var result=a.settle(round);
        assertTrue(result.sichuan().orElseThrow().exhausted());
        assertEquals(0,result.deltas().stream().mapToInt(i->i).sum());
        assertThrows(IllegalStateException.class,()->a.settle(round));
        assertEquals(1,a.history().size());
    }
}
