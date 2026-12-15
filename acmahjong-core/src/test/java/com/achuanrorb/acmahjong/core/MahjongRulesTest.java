package com.achuanrorb.acmahjong.core;

import java.util.List;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class MahjongRulesTest {
    private final MahjongRules rules=MahjongRules.standard();

    @Test void onlyReleasedRulesCanBeSelected() {
        assertEquals(List.of(rules,GuangzhouRules.INSTANCE,SichuanMode.BATTLE,SichuanMode.FLOW),MahjongRules.available());
        assertSame(rules,MahjongRules.find("fuzhou").orElseThrow());
        for (var id:List.of("unknown_branch","","unknown")) assertTrue(MahjongRules.find(id).isEmpty());
        assertSame(rules,new Match().rules());
        assertThrows(UnsupportedOperationException.class,()->rules.deck().clear());
    }

    @Test void seededDealsAndIndependentTables() {
        var a=new Match(0,8,rules);
        var b=new Match(1,2,rules);
        var order=rules.shuffled(27);
        assertEquals(Tile.shuffled(27),order);
        assertEquals(144,order.size());
        var round=a.start(order);
        var other=b.start(rules.shuffled(29));
        for (int seat=0;seat<4;seat++) assertEquals(rules.handSize()+(seat==0?1:0),round.hand(seat).size());
        assertThrows(IllegalStateException.class,()->a.settle(other));
        a.dissolve();
        assertFalse(b.finished());
        assertSame(other,b.active().orElseThrow());
    }

    @Test void testOnlyDealerPolicyStaysLocalAcrossRounds() {
        var alternate=(MahjongRules)java.lang.reflect.Proxy.newProxyInstance(MahjongRules.class.getClassLoader(),
                new Class<?>[]{MahjongRules.class},(proxy,method,args) -> switch (method.getName()) {
                    case "id" -> "test-only";
                    case "nextDealer" -> new MahjongRules.Dealer(2,0);
                    default -> method.invoke(rules,args);
                });
        var wall=FixedWall.order(FixedWall.plus(FixedWall.AB,TONG2,TONG2),
                FixedWall.plus(FixedWall.AB,TONG2),FixedWall.SCATTER,FixedWall.SCATTER);
        var a=new Match(0,2,alternate);
        var b=new Match(0,2);
        a.settle(a.start(wall));
        b.settle(b.start(wall));
        assertEquals(2,a.start(wall).dealer());
        assertEquals(0,b.start(wall).dealer());
        assertEquals(1,b.streak());
        assertSame(alternate,a.rules());
        assertTrue(MahjongRules.find(alternate.id()).isEmpty());
    }

    @Test void waitsRespectGoldAndMelds() {
        var before=List.of(WAN1,WAN2,WAN3,WAN4,WAN5,WAN6,WAN7,WAN8,WAN9,
                TIAO1,TIAO2,TIAO3,TIAO4,TIAO5,TIAO6,TONG2);
        var expected=List.of(new MahjongRules.Wait(TONG2,true,true),new MahjongRules.Wait(TONG9,true,false));
        assertEquals(expected,FuzhouRules.INSTANCE.waits(before,0,TONG9));
        assertEquals(expected,FuzhouRules.INSTANCE.waits(before.subList(3,16),1,TONG9));
        assertThrows(IllegalArgumentException.class,()->FuzhouRules.INSTANCE.waits(before,1,TONG9));
    }
}
