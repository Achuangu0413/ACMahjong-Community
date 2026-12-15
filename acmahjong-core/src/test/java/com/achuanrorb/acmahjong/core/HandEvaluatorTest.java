package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class HandEvaluatorTest {
    private static final Tile G = TONG9;
    private static List<Tile> withA(Tile... extra) {
        var hand = new ArrayList<>(List.of(WAN1, WAN2, WAN3, WAN4, WAN5, WAN6,
                TIAO1, TIAO2, TIAO3, TIAO4, TIAO5, TIAO6));
        hand.addAll(List.of(extra));
        return hand;
    }

    @Test void firstFiveAcceptanceHands() {
        var ordinary = withA(WAN7, WAN8, WAN9, G);
        check(ordinary, TONG2, Source.DISCARD, Win.DISCARD, 1);
        check(ordinary, TONG2, Source.DRAW, Win.SELF_DRAW, 2);
        check(withA(WAN7, WAN8, G, G), WAN9, Source.DISCARD, Win.GOLD_PAIR, 4);
        check(withA(TONG2, TONG5, G, G), G, Source.DRAW, Win.THREE_GOLD, 3);
        check(withA(TONG2, TONG2, G, G), G, Source.DRAW, Win.GOLD_TRIPLET, 8);
        assertTrue(evaluate(withA(WAN7, WAN8, WAN9, TONG5), 0, TONG2, G, Source.DISCARD).isEmpty());
    }

    private void check(List<Tile> hand, Tile incoming, Source source, Win expected, int multiplier) {
        var result = evaluate(hand, 0, incoming, G, source).orElseThrow();
        assertEquals(expected, result);
        assertEquals(multiplier, result.multiplier());
    }

    @Test void thirdGoldRequiresActualDrawUnlessHandIsComplete() {
        var broken = List.of(WAN1, WAN4, WAN7, TONG1, TONG4, TONG7, TIAO1, TIAO4, TIAO7,
                WAN2, WAN5, TONG2, TONG5, TIAO2, G, G);
        check(broken, G, Source.REPLACEMENT, Win.THREE_GOLD, 3);
        assertTrue(evaluate(broken, 0, G, G, Source.CLAIM_GOLD).isEmpty());
        assertTrue(evaluate(broken, 0, G, G, Source.DEALER_OPENING).isEmpty());
        check(withA(WAN7, WAN8, WAN9, G), G, Source.CLAIM_GOLD, Win.CLAIM_GOLD, 5);
        check(withA(TONG2, TONG2, G, G), G, Source.CLAIM_GOLD, Win.GOLD_TRIPLET, 8);
        check(withA(TONG2, TONG3, G, G), G, Source.DRAW, Win.GOLD_PAIR, 4);
    }

    @Test void declaredMeldsAndSuitBoundaries() {
        assertEquals(Optional.of(Win.SELF_DRAW), evaluate(List.of(TONG1), 5, TONG1, G, Source.DRAW));
        assertTrue(evaluate(List.of(WAN8, WAN9, TONG1, TIAO3), 4, TIAO3, G, Source.DRAW).isEmpty());
        assertEquals(Optional.of(Win.DISCARD), evaluate(List.of(WAN8, WAN9, G, TIAO3), 4, TIAO3, G, Source.DISCARD));
        assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(WHITE), 5, WAN1, G, Source.DRAW));
        assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(WAN1), 4, WAN1, G, Source.DRAW));
        assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(WAN1), 5, G, G, Source.DISCARD));
        assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(G, G, G, WAN1), 4, G, G, Source.DRAW));
    }

    @Test void fullHandBacktracksAndDoesNotTreatHeldGoldAsJustDrawn() {
        // 111 123 234 345 678 + 99: taking the ones as the pair cannot finish the hand.
        var hand = List.of(WAN1, WAN1, WAN1, WAN1, WAN2, WAN3, WAN2, WAN3, WAN4,
                WAN3, WAN4, WAN5, TIAO6, TIAO7, TIAO8, TONG9);
        assertEquals(Optional.of(Win.SELF_DRAW), evaluate(hand, 0, TONG9, WAN9, Source.DRAW));
        check(withA(TONG2, G, G, G), TONG5, Source.DRAW, Win.SELF_DRAW, 2);
        check(withA(TONG2, G, G, G), TONG5, Source.DISCARD, Win.DISCARD, 1);
    }

    // Independent oracle: generate every pair + meld, then mask arbitrary positions with gold.
    @Test void exhaustiveOneSuitWithFourDeclaredMelds() {
        var expected = new HashMap<List<Tile>, Integer>();
        var faces = List.of(WAN1, WAN2, WAN3, WAN4, WAN5, WAN6, WAN7, WAN8, WAN9, G);
        for (int pair = 0; pair < 9; pair++) {
            Tile p = faces.get(pair);
            for (int i = 0; i < 9; i++) {
                Tile t = faces.get(i);
                mask(expected, List.of(p, p, t, t, t));
                if (i < 7) mask(expected, List.of(p, p, t, faces.get(i + 1), faces.get(i + 2)));
            }
        }
        int checked = 0;
        for (int a = 0; a < 10; a++) for (int b = a; b < 10; b++)
        for (int c = b; c < 10; c++) for (int d = c; d < 10; d++) for (int e = d; e < 10; e++) {
            if (a == e || b == 9) continue;
            var hand = List.of(faces.get(a), faces.get(b), faces.get(c), faces.get(d), faces.get(e));
            var win = evaluate(hand.subList(1, 5), 4, hand.getFirst(), G, Source.DISCARD);
            assertEquals(expected.getOrDefault(hand, 0), win.map(Win::multiplier).orElse(0), hand::toString);
            checked++;
        }
        assertEquals(1983, checked);
    }

    private void mask(Map<List<Tile>, Integer> expected, List<Tile> natural) {
        for (int bits = 0; bits < 32; bits++) {
            var hand = new ArrayList<>(natural);
            for (int i = 0; i < 5; i++) if ((bits & (1 << i)) != 0) hand.set(i, G);
            Collections.sort(hand);
            int multiplier = (bits & 28) == 28 ? 8 : (bits & 3) == 3 ? 4 : 1;
            expected.merge(hand, multiplier, Math::max);
        }
    }
}
