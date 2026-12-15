package com.achuanrorb.acmahjong.core;

import java.util.*;

/** Candidate no-flower deal. No exposed gold or automatic Fuzhou opening decision. */
record ThirteenTileDeal(int dealer, List<List<Tile>> hands, List<Tile> wall) {
    ThirteenTileDeal {
        if (dealer < 0 || dealer >= 4 || hands.size() != 4) throw new IllegalArgumentException("Invalid seats");
        hands = hands.stream().map(List::copyOf).toList();
        wall = List.copyOf(wall);
        var all = new ArrayList<>(wall);
        for (int seat = 0; seat < 4; seat++) {
            if (hands.get(seat).size() != (seat == dealer ? 14 : 13)) throw new IllegalArgumentException("Hand size");
            all.addAll(hands.get(seat));
        }
        all.sort(null);
        if (!all.equals(ThirteenTileHand.DECK)) throw new IllegalArgumentException("Invalid 136-tile deck");
    }

    static ThirteenTileDeal deal(int dealer, List<Tile> order) {
        if (dealer < 0 || dealer >= 4 || order.size() != ThirteenTileHand.DECK.size())
            throw new IllegalArgumentException("Invalid dealer or deck size");
        var hands = new ArrayList<List<Tile>>();
        for (int i = 0; i < 4; i++) hands.add(new ArrayList<>());
        int index = 0;
        for (int batch : List.of(4, 4, 4, 1)) {
            for (int offset = 0; offset < 4; offset++) {
                hands.get(Math.floorMod(dealer - offset, 4)).addAll(order.subList(index, index + batch));
                index += batch;
            }
        }
        hands.get(dealer).add(order.get(index++));
        return new ThirteenTileDeal(dealer, hands, order.subList(index, order.size()));
    }
}
