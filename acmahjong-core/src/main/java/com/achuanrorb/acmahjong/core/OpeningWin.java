package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;

/** Terminal server-side result. Replace the winner's row and wall, never replay a discard. */
public record OpeningWin(int seat, Event event, Win win, List<Tile> hand,
                         List<Tile> wall, Optional<Tile> exchanged) {
    public enum Event { HEAVEN, CLAIM_GOLD, THREE_GOLD }

    public OpeningWin {
        hand = List.copyOf(hand);
        wall = List.copyOf(wall);
    }

    /** Pure adjudication of one pre-discard snapshot. Empty means the dealer can play. */
    public static Optional<OpeningWin> decide(Opening opening) {
        int dealer = opening.dealer();
        Tile gold = opening.gold();
        var original = opening.hands().get(dealer);
        var heaven = FuzhouRules.INSTANCE.evaluate(original.subList(0, FuzhouRules.INSTANCE.handSize()), 0, original.getLast(), gold, Source.DEALER_OPENING);
        if (heaven.isPresent()) return Optional.of(new OpeningWin(dealer, Event.HEAVEN,
                heaven.get(), original, opening.wall(), Optional.empty()));

        for (int offset = 1; offset < 4; offset++) {
            int seat = Math.floorMod(dealer - offset, 4);
            var claim = claim(opening, seat, opening.hands().get(seat), Optional.empty());
            if (claim.isPresent()) return claim;
        }

        // For equal payouts keep the first eligible exchange in the recorded deal order.
        Optional<OpeningWin> best = Optional.empty();
        for (int i = 0; i < original.size(); i++) {
            if (original.get(i) == gold) continue;
            var kept = new ArrayList<>(original);
            Tile removed = kept.remove(i);
            var candidate = claim(opening, dealer, kept, Optional.of(removed));
            if (candidate.isPresent() && (best.isEmpty()
                    || candidate.get().win().multiplier() > best.get().win().multiplier())) best = candidate;
        }
        if (best.isPresent()) return best;

        for (int offset = 0; offset < 4; offset++) {
            int seat = Math.floorMod(dealer - offset, 4);
            var hand = opening.hands().get(seat);
            if (Collections.frequency(hand, gold) == 3) return Optional.of(new OpeningWin(
                    seat, Event.THREE_GOLD, Win.THREE_GOLD, hand, opening.wall(), Optional.empty()));
        }
        return Optional.empty();
    }

    private static Optional<OpeningWin> claim(Opening opening, int seat, List<Tile> kept, Optional<Tile> removed) {
        Tile gold = opening.gold();
        return FuzhouRules.INSTANCE.evaluate(kept, 0, gold, gold, Source.CLAIM_GOLD).map(win -> {
            var hand = new ArrayList<>(kept);
            hand.add(gold);
            return new OpeningWin(seat, Event.CLAIM_GOLD, win, hand,
                    opening.wall().subList(0, opening.wall().size() - 1), removed);
        });
    }
}
