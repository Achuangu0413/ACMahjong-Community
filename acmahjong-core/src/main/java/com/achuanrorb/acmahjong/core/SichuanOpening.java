package com.achuanrorb.acmahjong.core;

import java.util.*;
import com.achuanrorb.acmahjong.core.SichuanRules.Deal;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;

/** Table-owned opening. Keep each seat's immutable view private and use it as a one-shot action token. */
public final class SichuanOpening {
    public enum Phase { EXCHANGE, MISSING_SUIT, READY }
    public enum Direction {
        NEXT(-1), OPPOSITE(2), PREVIOUS(1);
        final int offset;
        Direction(int offset) { this.offset = offset; }
    }
    public record View(List<Tile> hand, Set<Integer> selected, boolean confirmed, Suit missing) {
        public View {
            hand = List.copyOf(hand);
            selected = Set.copyOf(selected);
        }
    }

    private final Direction direction;
    public static SichuanOpening start(SichuanRules mode, int dealer, long seed) {
        var random = new SplittableRandom(seed);
        var deal = mode.deal(dealer, SichuanRules.shuffled(random.nextLong()));
        return new SichuanOpening(deal, Direction.values()[random.nextInt(Direction.values().length)]);
    }

    public Direction direction() { return direction; }
    public SichuanRules mode() { return deal.mode(); }

    private final View[] views = new View[4];
    private Deal deal;
    private Phase phase = Phase.EXCHANGE;

    SichuanOpening(Deal deal, Direction direction) {
        this.deal = Objects.requireNonNull(deal);
        this.direction = Objects.requireNonNull(direction);
        resetViews();
    }

    private void resetViews() {
        for (int seat = 0; seat < 4; seat++) views[seat] = new View(deal.hands().get(seat), Set.of(), false, null);
    }

    public Phase phase() { return phase; }
    public View view(int seat) { return views[seat]; }
    /** One snapshot for the round engine. Do not deal again when leaving the opening. */
    record Ready(Deal deal, Direction direction, List<Suit> missing) {
        Ready { missing = List.copyOf(missing); }
    }

    Ready ready() {
        return new Ready(readyDeal(), direction, Arrays.stream(views).map(View::missing).toList());
    }

    Deal readyDeal() {
        if (phase != Phase.READY) throw new IllegalStateException("Opening in progress");
        return deal;
    }

    private boolean pending(int seat, View token, Phase expected) {
        return seat >= 0 && seat < 4 && phase == expected && token == views[seat] && !token.confirmed();
    }

    public boolean toggle(int seat, View token, int index) {
        if (!pending(seat, token, Phase.EXCHANGE) || index < 0 || index >= token.hand().size()) return false;
        var selected = new HashSet<>(token.selected());
        if (!selected.remove(index)) {
            if (selected.size() == 3) return false;
            if (selected.isEmpty() && token.hand().stream().filter(t -> Suit.of(t) == Suit.of(token.hand().get(index))).count() < 3)
                return false;
            if (selected.stream().anyMatch(i -> Suit.of(token.hand().get(i)) != Suit.of(token.hand().get(index))))
                return false;
            selected.add(index);
        }
        views[seat] = new View(token.hand(), selected, false, null);
        return true;
    }

    public boolean confirm(int seat, View token) {
        if (!pending(seat, token, Phase.EXCHANGE) || token.selected().size() != 3) return false;
        views[seat] = new View(token.hand(), token.selected(), true, null);
        if (Arrays.stream(views).allMatch(View::confirmed)) exchange();
        return true;
    }

    // Complete a partial selection on timeout without changing the player's chosen suit.
    public boolean automatic(int seat, View token) {
        if (phase == Phase.READY || !pending(seat, token, phase)) return false;
        var counts = new EnumMap<Suit,Integer>(Suit.class);
        for (Suit suit : Suit.values()) counts.put(suit, 0);
        for (var tile : token.hand()) counts.merge(Suit.of(tile), 1, Integer::sum);
        if (phase == Phase.MISSING_SUIT)
            return choose(seat, token, Collections.min(counts.keySet(), Comparator.comparingInt(counts::get)));
        var suit = token.selected().isEmpty() ? counts.keySet().stream().filter(t -> counts.get(t) >= 3)
                .min(Comparator.comparingInt(counts::get)).orElseThrow() : Suit.of(token.hand().get(token.selected().iterator().next()));
        for (int i = 0; i < token.hand().size() && views[seat].selected().size() < 3; i++) {
            if (!views[seat].selected().contains(i) && Suit.of(token.hand().get(i)) == suit) toggle(seat, views[seat], i);
        }
        return confirm(seat, views[seat]);
    }

    private void exchange() {
        var hands = new ArrayList<List<Tile>>();
        for (int seat = 0; seat < 4; seat++) {
            var own = views[seat];
            var source = views[Math.floorMod(seat - direction.offset, 4)];
            var hand = new ArrayList<Tile>();
            for (int i = 0; i < own.hand().size(); i++) if (!own.selected().contains(i)) hand.add(own.hand().get(i));
            source.selected().stream().sorted().map(source.hand()::get).forEach(hand::add);
            hands.add(hand);
        }
        deal = new Deal(deal.mode(), deal.dealer(), hands, deal.wall());
        resetViews();
        phase = Phase.MISSING_SUIT;
    }

    public boolean choose(int seat, View token, Suit missing) {
        if (!pending(seat, token, Phase.MISSING_SUIT) || missing == null) return false;
        views[seat] = new View(token.hand(), Set.of(), true, missing);
        if (Arrays.stream(views).allMatch(View::confirmed)) phase = Phase.READY;
        return true;
    }
}
