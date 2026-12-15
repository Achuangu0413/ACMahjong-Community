package com.achuanrorb.acmahjong.core;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import static com.achuanrorb.acmahjong.core.Tile.*;

/** Immutable score sheet. Seat order is absolute, not relative to the winner. */
public record Settlement(int dealer, int streak, Optional<Round.Winner> winner,
                         Optional<OpeningWin.Event> openingEvent, int goldCount,
                         int flowerPoints, int openKongs, int concealedKongs, Optional<GuangzhouScore> guangzhou,
                         Optional<SichuanScore> sichuan) {
    public Settlement(int dealer, int streak, Optional<Round.Winner> winner, Optional<OpeningWin.Event> openingEvent,
                      int goldCount, int flowerPoints, int openKongs, int concealedKongs, Optional<GuangzhouScore> guangzhou) {
        this(dealer,streak,winner,openingEvent,goldCount,flowerPoints,openKongs,concealedKongs,guangzhou,Optional.empty());
    }
    public Settlement(int dealer, int streak, Optional<Round.Winner> winner, Optional<OpeningWin.Event> openingEvent,
                      int goldCount, int flowerPoints, int openKongs, int concealedKongs) {
        this(dealer,streak,winner,openingEvent,goldCount,flowerPoints,openKongs,concealedKongs,Optional.empty());
    }
    public List<Integer> winningSeats() {
        if (sichuan.isPresent()) return sichuan.get().winners().stream().distinct().toList();
        return guangzhou.map(g -> g.winners().keySet().stream().sorted().toList())
                .orElseGet(() -> winner.stream().map(Round.Winner::seat).toList());
    }

    public static Settlement calculate(Round round, int streak) {
        if (streak < 0) throw new IllegalArgumentException("negative dealer streak");
        if (round.phase() == Round.Phase.EXHAUSTED)
            return new Settlement(round.dealer(), streak, Optional.empty(), Optional.empty(), 0, 0, 0, 0);
        var winner = round.winner().orElseThrow(() -> new IllegalStateException("round in progress"));
        int seat = winner.seat();
        return score(round.dealer(), streak, winner, round.openingWin().map(OpeningWin::event),
                round.gold(), round.hand(seat), round.flowers(seat), round.melds(seat));
    }

    static Settlement score(int dealer, int streak, Round.Winner winner, Optional<OpeningWin.Event> event,
                            Tile gold, List<Tile> hand, List<Tile> flowers, List<Meld> melds) {
        int open = 0, concealed = 0;
        for (var meld : melds) {
            if (meld.openKong()) open++;
            if (meld.kind() == Meld.Kind.CONCEALED_KONG) concealed++;
        }
        return new Settlement(dealer, streak, Optional.of(winner), event, Collections.frequency(hand, gold),
                countFlowers(flowers), open, concealed);
    }

    private static int countFlowers(List<Tile> flowers) {
        var counts = new EnumMap<Tile, Integer>(Tile.class);
        int points = flowers.size();
        for (Tile tile : flowers) {
            if (counts.merge(tile, 1, Integer::sum) == 4) points += 2;
        }
        if (counts.keySet().containsAll(List.of(SPRING, SUMMER, AUTUMN, WINTER))) points += 2;
        if (counts.keySet().containsAll(List.of(PLUM, ORCHID, BAMBOO, CHRYSANTHEMUM))) points += 2;
        return points;
    }

    public int base() {
        return winner.isEmpty() ? 0 : 3 + goldCount + flowerPoints + openKongs + 2 * concealedKongs + 2 * streak;
    }

    public int payment() {
        return winner.map(w -> base() * w.win().multiplier()).orElse(0);
    }

    public List<Integer> deltas() {
        if (sichuan.isPresent()) return sichuan.get().deltas();
        if (guangzhou.isPresent()) return guangzhou.get().deltas();
        int pay = payment();
        int seat = winner.map(Round.Winner::seat).orElse(-1);
        return List.of(seat == 0 ? 3 * pay : -pay, seat == 1 ? 3 * pay : -pay,
                seat == 2 ? 3 * pay : -pay, seat == 3 ? 3 * pay : -pay);
    }
}
