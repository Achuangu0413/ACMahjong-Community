package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.ThirteenTileHand.*;
import static org.junit.jupiter.api.Assertions.*;

class ThirteenTileHandTest {
    private static final List<Tile> BASE = List.of(WAN1,WAN2,WAN3,TONG4,TONG5,TONG6,RED,RED,RED,EAST,EAST);

    @Test void honorsArePlayableWithoutChangingFuzhou() {
        assertEquals(136, DECK.size());
        assertEquals(4, Collections.frequency(DECK, WHITE));
        assertFalse(DECK.contains(SPRING));
        assertTrue(EAST.isFlower());
        assertEquals(144, MahjongRules.standard().deck().size());
        assertSame(GuangzhouRules.INSTANCE, MahjongRules.find("guangdong").orElseThrow());
    }

    @Test void numberedWaitsAndHonorPair() {
        var hand = FixedWall.plus(BASE, TIAO3,TIAO4);
        assertEquals(List.of(TIAO2,TIAO5), waits(hand, List.of()));
        var won = FixedWall.plus(hand, TIAO5);
        var shape = shapes(won, List.of()).getFirst();
        assertEquals(EAST, shape.pair());
        assertEquals(List.of(RED), shape.triplets());
        var single = new ArrayList<>(won);
        single.remove(EAST);
        assertEquals(List.of(EAST), waits(single, List.of()));
    }

    @Test void noHonorOrCrossSuitRuns() {
        assertTrue(shapes(FixedWall.plus(BASE, SOUTH,WEST,NORTH), List.of()).isEmpty());
        assertTrue(shapes(FixedWall.plus(BASE, WAN8,WAN9,TONG1), List.of()).isEmpty());
    }

    @Test void keepsBothScoringDecompositions() {
        var hand = List.of(WAN1,WAN1,WAN1,WAN2,WAN2,WAN2,WAN3,WAN3,WAN3,RED,RED,RED,WHITE,WHITE);
        var candidates = shapes(hand, List.of());
        assertEquals(2, candidates.size());
        assertTrue(candidates.stream().anyMatch(s -> s.triplets().size() == 4));
        assertTrue(candidates.stream().anyMatch(s -> s.sequenceStarts().size() == 3));
    }

    @Test void declaredKongUsesOneGroupAndAllFourCopies() {
        var kong = new Meld(Meld.Kind.CONCEALED_KONG, Collections.nCopies(4,TIAO2),0);
        var hand = FixedWall.plus(BASE.subList(0,8),RED,EAST);
        assertEquals(List.of(EAST), waits(hand,List.of(kong)));
        assertFalse(shapes(BASE,List.of(kong)).isEmpty());
        var blocked = FixedWall.plus(BASE.subList(0,6),EAST,EAST,TIAO3,TIAO4);
        assertEquals(List.of(TIAO5), waits(blocked,List.of(kong)));
        assertThrows(IllegalArgumentException.class, () -> shapes(FixedWall.plus(hand,TIAO2), List.of(kong)));
    }

    @Test void rejectsMalformedInputs() {
        assertThrows(IllegalArgumentException.class, () -> waits(BASE,List.of()));
        assertThrows(IllegalArgumentException.class, () -> waits(FixedWall.plus(BASE,SPRING,WAN1),List.of()));
        var invalid = new Meld(Meld.Kind.CHOW,List.of(EAST,SOUTH,WEST),2);
        assertThrows(IllegalArgumentException.class, () -> shapes(BASE,List.of(invalid)));
    }
}
