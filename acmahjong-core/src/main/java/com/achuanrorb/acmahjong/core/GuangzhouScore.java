package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.GuangzhouHand.Pattern;

public record GuangzhouScore(Map<Integer,Pattern> winners, Source source, List<Integer> deltas, int nextDealer) {
    public enum Source { DRAW, DISCARD, REPLACEMENT, ROB_KONG, EXHAUSTED }
    public GuangzhouScore {
        winners = Map.copyOf(winners);
        deltas = List.copyOf(deltas);
    }

    static GuangzhouScore settle(int dealer, int actor, Source source, Map<Integer,Pattern> winners,
                                 List<List<Meld>> melds) {
        boolean draw = source == Source.DRAW || source == Source.REPLACEMENT;
        if (dealer < 0 || dealer > 3 || actor < 0 || actor > 3 || melds.size() != 4
                || winners.isEmpty() != (source == Source.EXHAUSTED)
                || (draw ? !winners.keySet().equals(Set.of(actor)) : winners.containsKey(actor)))
            throw new IllegalArgumentException("Invalid result");
        int[] delta = new int[4];
        for (var win : winners.entrySet()) {
            int seat = win.getKey();
            if (seat < 0 || seat > 3) throw new IllegalArgumentException("Winner seat");
            int base = win.getValue().points;
            if (source == Source.REPLACEMENT || source == Source.ROB_KONG) base *= 2;
            if (draw) payAll(delta, seat, base);
            else pay(delta, actor, seat, base);
        }
        // Only committed groups count. An interrupted upgrade remains a pung.
        for (int seat = 0; seat < 4; seat++) for (var m : melds.get(seat)) {
            switch (m.kind()) {
                case OPEN_KONG -> pay(delta, m.fromSeat(), seat, 3);
                case CONCEALED_KONG -> payAll(delta, seat, 2);
                case ADDED_KONG -> payAll(delta, seat, 1);
                default -> { }
            }
        }
        int next = winners.isEmpty() ? dealer : winners.size() > 1 ? actor : winners.keySet().iterator().next();
        return new GuangzhouScore(winners, source, Arrays.stream(delta).boxed().toList(), next);
    }
    private static void payAll(int[] delta, int seat, int points) {
        for (int s = 0; s < 4; s++) if (s != seat) pay(delta, s, seat, points);
    }
    private static void pay(int[] delta, int from, int to, int points) {
        if (from < 0 || from > 3 || from == to) throw new IllegalArgumentException("Invalid payer");
        delta[from] -= points;
        delta[to] += points;
    }
}
