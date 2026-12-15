package com.achuanrorb.acmahjong.core;

import static com.achuanrorb.acmahjong.core.FixedWall.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.HandEvaluator.Win;
import static com.achuanrorb.acmahjong.core.OpeningWin.Event;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class OpeningWinTest {
    @Test void heavenBeatsClaimAndLeavesGoldOnWall() {
        var game = deal(1, plus(AB, TONG2, TONG2), plus(AB, TONG2), SCATTER, SCATTER);
        var result = OpeningWin.decide(game).orElseThrow();
        assertEquals(1, result.seat());
        assertEquals(Event.HEAVEN, result.event());
        assertEquals(Win.SELF_DRAW, result.win());
        assertEquals(game.wall(), result.wall());
        assertEquals(game.hands().get(1), result.hand());
        assertTrue(result.exchanged().isEmpty());
    }

    @Test void nearestClaimBeatsLaterGoldTripletAndDealerExchange() {
        var later = plus(AB.subList(0, 12), TONG3, TONG3, TONG9, TONG9);
        for (int dealer = 0; dealer < 4; dealer++) {
            var game = deal(dealer, plus(AB, TONG2, TONG6), plus(AB, TONG2), later, SCATTER);
            var result = OpeningWin.decide(game).orElseThrow();
            assertEquals((dealer + 3) % 4, result.seat());
            assertEquals(Event.CLAIM_GOLD, result.event());
            assertEquals(Win.CLAIM_GOLD, result.win());
            assertEquals(plus(AB, TONG2, TONG9), result.hand());
            assertTrue(result.exchanged().isEmpty());
            assertEquals(game.wall().subList(0, game.wall().size() - 1), result.wall());
            assertEquals(result, OpeningWin.decide(game).orElseThrow());
            var skipped = deal(dealer, plus(AB, TONG2, TONG6), SCATTER, later, SCATTER);
            assertEquals(Win.GOLD_TRIPLET, OpeningWin.decide(skipped).orElseThrow().win());
        }
    }

    @Test void heavenBeatsEvenAHigherPayingExchange() {
        var original = plus(AB.subList(0, 12), TONG3, TONG3, TONG9, TONG9, TONG6);
        var game = deal(2, original, SCATTER, SCATTER, SCATTER);
        var result = OpeningWin.decide(game).orElseThrow();
        assertEquals(Event.HEAVEN, result.event());
        assertEquals(Win.SELF_DRAW, result.win());
        assertTrue(result.exchanged().isEmpty());
    }

    @Test void dealerExchangeIsSeparateFromDiscard() {
        var original = plus(AB.subList(0, 12), TONG2, TONG3, TONG5, TONG9, TONG8);
        var game = deal(2, original, SCATTER, SCATTER, SCATTER);
        var result = OpeningWin.decide(game).orElseThrow();
        assertEquals(2, result.seat());
        assertEquals(Event.CLAIM_GOLD, result.event());
        // 3-gold-5 and 8-gold: removing the two is the earliest winning exchange.
        assertEquals(Optional.of(TONG2), result.exchanged());
        assertEquals(Win.CLAIM_GOLD, result.win());
        assertEquals(2, Collections.frequency(result.hand(), TONG9));
        assertEquals(original, game.hands().get(2));
        assertEquals(game.wall().size() - 1, result.wall().size());
    }

    @Test void threeHeldGoldOnlyAfterAllClaimsFail() {
        var three = plus(SCATTER.subList(0, 13), TONG9, TONG9, TONG9);
        var game = deal(0, plus(SCATTER, TONG3), three, SCATTER, SCATTER);
        var result = OpeningWin.decide(game).orElseThrow();
        assertEquals(3, result.seat());
        assertEquals(Event.THREE_GOLD, result.event());
        assertEquals(Win.THREE_GOLD, result.win());
        assertEquals(three, result.hand());
        assertEquals(game.wall(), result.wall());
        var priority = deal(0, plus(AB, TONG2, TONG6), three, SCATTER, SCATTER);
        assertEquals(Event.CLAIM_GOLD, OpeningWin.decide(priority).orElseThrow().event());
    }

    @Test void terminalSnapshotsConserveAllPhysicalTiles() {
        int wins = 0;
        for (int seed = 0; seed < 1000; seed++) {
            var game = Opening.deal(seed % 4, shuffled(seed));
            var decision = OpeningWin.decide(game);
            if (decision.isEmpty()) continue;
            wins++;
            var result = decision.get();
            var all = new ArrayList<>(result.wall());
            result.exchanged().ifPresent(all::add);
            for (int seat = 0; seat < 4; seat++) {
                all.addAll(game.flowers().get(seat));
                all.addAll(seat == result.seat() ? result.hand() : game.hands().get(seat));
            }
            Collections.sort(all);
            assertEquals(deck(), all);
        }
        assertTrue(wins > 0);
    }

    @Test void noWinAllowsFirstDiscard() {
        assertTrue(OpeningWin.decide(deal(3, plus(SCATTER, TONG3), SCATTER, SCATTER, SCATTER)).isEmpty());
    }
}
