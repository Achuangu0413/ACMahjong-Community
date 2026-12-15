package com.achuanrorb.acmahjong.core;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.FixedWall.*;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static org.junit.jupiter.api.Assertions.*;

class SettlementTest {
    private static final List<Tile> HEAVEN = order(plus(AB, TONG2, TONG2), plus(AB, TONG2), SCATTER, SCATTER);
    private static final List<Tile> DRAW = order(plus(SCATTER, TONG3), SCATTER, SCATTER, SCATTER);

    @Test void firstFiveScoreSheets() {
        var flowers = List.of(SPRING, EAST);
        check(plus(AB, TONG9), TONG2, Source.DISCARD, flowers, 6);
        check(plus(AB, TONG9), TONG2, Source.DRAW, flowers, 12);
        var a = AB.subList(0, 12);
        check(plus(a, WAN7, WAN8, TONG9, TONG9), WAN9, Source.DISCARD, List.of(), 20);
        check(plus(a, TONG2, TONG5, TONG9, TONG9), TONG9, Source.DRAW, List.of(), 18);
        check(plus(a, TONG2, TONG2, TONG9, TONG9), TONG9, Source.DRAW, List.of(), 48);
    }

    private void check(List<Tile> before, Tile incoming, Source source, List<Tile> flowers, int pay) {
        var win = evaluate(before, 0, incoming, TONG9, source).orElseThrow();
        var result = Settlement.score(2, 0, new Round.Winner(0, win, source), Optional.empty(),
                TONG9, plus(before, incoming), flowers, List.of());
        assertEquals(List.of(3 * pay, -pay, -pay, -pay), result.deltas());
    }

    @Test void openingClaimsIncludeExposedGoldButHeavenDoesNot() {
        var match = new Match(1);
        var claim = match.settle(match.start(order(plus(AB, TONG2, TONG6), plus(AB, TONG2), SCATTER, SCATTER)));
        assertEquals(OpeningWin.Event.CLAIM_GOLD, claim.openingEvent().orElseThrow());
        assertEquals(1, claim.goldCount());
        assertEquals(List.of(60, -20, -20, -20), claim.deltas());
        var heaven = match.settle(match.start(HEAVEN));
        assertEquals(OpeningWin.Event.HEAVEN, heaven.openingEvent().orElseThrow());
        assertEquals(0, heaven.goldCount());
        assertEquals(List.of(18, -6, -6, -6), heaven.deltas());
    }

    @Test void flowerSetsAndKongsAreCountedOnce() {
        var flowers = List.of(EAST, EAST, EAST, EAST, SPRING, SUMMER, AUTUMN, WINTER,
                PLUM, ORCHID, BAMBOO, CHRYSANTHEMUM, WHITE, WHITE, WHITE);
        var groups = List.of(new Meld(Meld.Kind.OPEN_KONG, Collections.nCopies(4, TONG1), 0),
                new Meld(Meld.Kind.ADDED_KONG, Collections.nCopies(4, TONG2), 1),
                new Meld(Meld.Kind.CONCEALED_KONG, Collections.nCopies(4, TONG3), 2),
                new Meld(Meld.Kind.PUNG, Collections.nCopies(3, TONG4), 3));
        var result = Settlement.score(1, 2, new Round.Winner(2, Win.SELF_DRAW, Source.REPLACEMENT),
                Optional.empty(), TONG9, List.of(WAN1, WAN2, WAN3, WAN5, TONG9), flowers, groups);
        assertEquals(21, result.flowerPoints());
        assertEquals(2, result.openKongs());
        assertEquals(1, result.concealedKongs());
        assertEquals(33, result.base());
        assertEquals(List.of(-66, -66, 198, -66), result.deltas());
    }

    @Test void eightRoundsPreserveStreakOnDrawAndRotateToNextNotWinner() {
        var match = new Match(0);
        match.settle(match.start(HEAVEN));
        assertEquals(1, match.streak());
        var draw = match.start(DRAW);
        while (draw.phase() == Round.Phase.DISCARD) {
            int index = 0;
            var hand = draw.hand(draw.turn());
            while (hand.get(index) == draw.gold()) index++;
            assertTrue(draw.discard(draw.turn(), index, draw.revision()));
            assertTrue(draw.resolve(Map.of(), draw.revision()));
        }
        assertEquals(List.of(0, 0, 0, 0), match.settle(draw).deltas());
        assertEquals(0, match.dealer());
        assertEquals(1, match.streak());
        var other = match.settle(match.start(order(plus(SCATTER, TONG3), SCATTER, plus(AB, TONG2), SCATTER)));
        assertEquals(List.of(-30, -30, 90, -30), other.deltas());
        assertEquals(3, match.dealer());
        assertEquals(0, match.streak());
        for (int i = 0; i < 5; i++) {
            assertFalse(match.finished());
            assertEquals(6 + 4 * i, match.settle(match.start(HEAVEN)).payment());
        }
        assertTrue(match.finished());
        assertEquals(8, match.history().size());
        assertEquals(List.of(-82, -106, 14, 174), match.totals());
        assertThrows(IllegalStateException.class, () -> match.start(DRAW));
    }

    @Test void replayMatchesStayZeroSumAndScoreOnlyWinnerTiles() {
        int discardWins = 0, selfWins = 0;
        for (int game = 0; game < 50; game++) {
            var match = new Match(game % 4);
            while (!match.finished()) {
                var r = match.start(shuffled(8L * game + match.history().size()));
                while (r.phase() == Round.Phase.DISCARD) {
                    if (r.declareSelfWin(r.turn(), r.revision())) {
                        selfWins++;
                        break;
                    }
                    var hand = r.hand(r.turn());
                    int i = 0;
                    while (hand.get(i) == r.gold()) i++;
                    assertTrue(r.discard(r.turn(), i, r.revision()));
                    var claims = new java.util.HashSet<Integer>();
                    for (int seat = 0; seat < 4; seat++) if (r.discardWin(seat).isPresent()) claims.add(seat);
                    if (!claims.isEmpty()) discardWins++;
                    assertTrue(r.resolveWins(claims, r.revision()));
                }
                var score = match.settle(r);
                assertEquals(0, score.deltas().stream().mapToInt(Integer::intValue).sum());
                assertEquals(0, match.totals().stream().mapToInt(Integer::intValue).sum());
                score.winner().ifPresent(w -> {
                    assertEquals(Collections.frequency(r.hand(w.seat()), r.gold()), score.goldCount());
                    assertEquals(3 * score.payment(), score.deltas().get(w.seat()));
                });
            }
        }
        assertTrue(discardWins > 0 && selfWins > 0);
    }

    @Test void rejectsStaleForeignAndPrematureSettlementAndKeepsPostedScores() {
        var match = new Match(0);
        var first = match.start(HEAVEN);
        assertThrows(IllegalStateException.class, () -> match.start(DRAW));
        assertThrows(IllegalStateException.class, () -> match.settle(new Match(0).start(HEAVEN)));
        match.settle(first);
        assertThrows(IllegalStateException.class, () -> match.settle(first));
        var next = match.start(DRAW);
        assertThrows(IllegalStateException.class, () -> match.settle(first));
        assertThrows(IllegalStateException.class, () -> match.settle(next));
        assertSame(next, match.active().orElseThrow());
        match.dissolve();
        assertTrue(match.finished());
        assertTrue(match.active().isEmpty());
        assertEquals(1, match.history().size());
        assertEquals(List.of(18, -6, -6, -6), match.totals());
        assertThrows(IllegalStateException.class, () -> match.settle(next));
    }
}
