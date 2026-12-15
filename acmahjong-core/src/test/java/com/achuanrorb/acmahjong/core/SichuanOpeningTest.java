package com.achuanrorb.acmahjong.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.achuanrorb.acmahjong.core.SichuanRules.*;
import static com.achuanrorb.acmahjong.core.SichuanOpening.*;

class SichuanOpeningTest {
    @Test void staleForeignAndDuplicateActionsCannotChangeSelections() {
        var deal = BLOOD_BATTLE.deal(0, DECK);
        var opening = new SichuanOpening(deal, Direction.NEXT);
        var initial = opening.view(0);
        assertThrows(IllegalStateException.class, opening::readyDeal);
        assertFalse(opening.choose(0, initial, Suit.WAN));
        assertFalse(opening.toggle(1, initial, 0));
        assertFalse(opening.toggle(0, new SichuanOpening(deal, Direction.NEXT).view(0), 0));
        assertFalse(opening.toggle(0, initial, -1));
        assertTrue(opening.toggle(0, initial, 0));
        assertFalse(opening.toggle(0, initial, 0));
        assertFalse(opening.toggle(0, opening.view(0), 13));
        assertFalse(opening.confirm(0, opening.view(0)));
        assertTrue(opening.toggle(0, opening.view(0), 0));
        assertEquals(initial, opening.view(0));
        assertFalse(opening.toggle(0, initial, 1));
        for (int i = 0; i < 3; i++) assertTrue(opening.toggle(0, opening.view(0), i));
        assertFalse(opening.toggle(0, opening.view(0), 3));
        var selected = opening.view(0);
        assertTrue(opening.confirm(0, selected));
        assertFalse(opening.confirm(0, selected));
        assertFalse(opening.toggle(0, opening.view(0), 0));
    }

    @Test void exchangeIsSimultaneousAndMissingSuitsAreIndependent() {
        for (var direction : Direction.values()) for (int seed = 0; seed < 100; seed++) {
            var deal = BLOOD_BATTLE.deal(seed % 4, shuffled(seed));
            var opening = new SichuanOpening(deal, direction);
            var outgoing = new ArrayList<List<Tile>>();
            var retained = new ArrayList<List<Tile>>();
            for (var hand : deal.hands()) {
                var rest = new ArrayList<>(hand);
                var suit = Arrays.stream(Suit.values()).filter(x -> hand.stream().filter(t -> Suit.of(t)==x).count() >= 3).findFirst().orElseThrow();
                var sent = hand.stream().filter(t -> Suit.of(t)==suit).limit(3).toList();
                sent.forEach(rest::remove);
                outgoing.add(sent);
                retained.add(rest);
            }
            var first = opening.view(0);
            for (int seat : List.of(2,3,1,0)) {
                assertEquals(Phase.EXCHANGE, opening.phase());
                assertSame(first, opening.view(0));
                var hand = deal.hands().get(seat);
                var suit = Suit.of(outgoing.get(seat).getFirst());
                for (int i=0; opening.view(seat).selected().size()<3; i++)
                    if (Suit.of(hand.get(i))==suit) assertTrue(opening.toggle(seat, opening.view(seat), i));
                assertTrue(opening.confirm(seat, opening.view(seat)));
            }
            assertEquals(Phase.MISSING_SUIT, opening.phase());
            assertFalse(opening.choose(0, first, Suit.WAN));
            assertThrows(IllegalStateException.class, opening::readyDeal);
            for (int seat = 0; seat < 4; seat++) {
                int source = (seat + switch (direction) { case NEXT -> 1; case PREVIOUS -> 3; case OPPOSITE -> 2; }) % 4;
                var expected = new ArrayList<>(retained.get(seat));
                expected.addAll(outgoing.get(source));
                var view = opening.view(seat);
                assertEquals(expected, view.hand());
                assertTrue(view.selected().isEmpty());
                assertNull(view.missing());
                assertEquals(Phase.MISSING_SUIT, opening.phase());
                assertTrue(opening.choose(seat, view, Suit.values()[seat%3]));
                assertFalse(opening.choose(seat, opening.view(seat), Suit.TONG));
                assertEquals(Suit.values()[seat%3], opening.view(seat).missing());
            }
            assertEquals(Phase.READY, opening.phase());
            assertEquals(List.of(Suit.WAN,Suit.TONG,Suit.TIAO,Suit.WAN), opening.ready().missing());
            assertEquals(direction, opening.ready().direction());
            assertEquals(deal.wall(), opening.ready().deal().wall());
            assertEquals(deal.dealer(), opening.readyDeal().dealer());
        }
    }

    @Test void cannotStartWithTooFewTilesOrHandOffEarly() {
        var opening = new SichuanOpening(BLOOD_BATTLE.deal(0, DECK), Direction.NEXT);
        assertThrows(IllegalStateException.class, opening::ready);
        for (int seed=0;seed<100;seed++) {
            var table = start(BLOOD_BATTLE, 0, seed);
            var token = table.view(0);
            for (int i=0;i<token.hand().size();i++) {
                var suit = Suit.of(token.hand().get(i));
                if (token.hand().stream().filter(t -> Suit.of(t)==suit).count() >= 3) continue;
                assertFalse(table.toggle(0, token, i));
                assertSame(token, table.view(0));
                return;
            }
        }
        fail("No short suit fixture");
    }

    @Test void oneDirectionPerSeedAndAutomaticCompletion() {
        var seen = EnumSet.noneOf(Direction.class);
        for (int seed=0; seed<300; seed++) {
            var opening = start(BLOOD_BATTLE, seed%4, seed);
            var direction = opening.direction();
            seen.add(direction);
            assertEquals(direction, start(BLOOD_BATTLE, seed%4, seed).direction());
            var initial = opening.view(0);
            int index = 0;
            while (!opening.toggle(0, initial, index)) index++;
            assertFalse(opening.automatic(0, initial));
            assertTrue(opening.automatic(0, opening.view(0)));
            assertTrue(opening.view(0).selected().contains(index));
            assertEquals(1, opening.view(0).selected().stream().map(initial.hand()::get).map(Suit::of).distinct().count());
            for (int i=1; i<4; i++) assertTrue(opening.automatic(i, opening.view(i)));
            assertEquals(Phase.MISSING_SUIT, opening.phase());
            for (int i=0; i<4; i++) assertTrue(opening.automatic(i, opening.view(i)));
            assertEquals(direction, opening.direction());
            assertEquals(Phase.READY, opening.phase());
        }
        assertEquals(EnumSet.allOf(Direction.class), seen);
    }
}
