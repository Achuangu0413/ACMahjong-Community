package com.achuanrorb.acmahjong.core;

import java.util.*;

/** Shared foundation. Register only once full round and settlement adapters exist. */
public enum SichuanRules {
    BLOOD_BATTLE(true), BLOOD_FLOW(false);

    final boolean retireAfterWin;
    SichuanRules(boolean retireAfterWin) { this.retireAfterWin = retireAfterWin; }

    public enum Suit {
        WAN, TONG, TIAO;

        public static Suit of(Tile tile) {
            if (!FACES.contains(tile)) throw new IllegalArgumentException("Not a suited tile: " + tile);
            return switch (tile.ordinal() / 9) {
                case 0 -> WAN;
                case 1 -> TONG;
                default -> TIAO;
            };
        }
    }

    static final List<Tile> FACES = List.copyOf(EnumSet.range(Tile.WAN1, Tile.TIAO9));
    static final List<Tile> DECK = FACES.stream().flatMap(t -> Collections.nCopies(4, t).stream()).toList();

    static List<Tile> shuffled(long seed) {
        var order = new ArrayList<>(DECK);
        Collections.shuffle(order, new Random(seed));
        return List.copyOf(order);
    }

    record Deal(SichuanRules mode, int dealer, List<List<Tile>> hands, List<Tile> wall) {
        Deal {
            Objects.requireNonNull(mode);
            if (dealer < 0 || dealer >= 4 || hands.size() != 4) throw new IllegalArgumentException("Invalid seats");
            hands = hands.stream().map(List::copyOf).toList();
            wall = List.copyOf(wall);
            var all = new ArrayList<>(wall);
            for (int seat = 0; seat < 4; seat++) {
                if (hands.get(seat).size() != (seat == dealer ? 14 : 13)) throw new IllegalArgumentException("Hand size");
                all.addAll(hands.get(seat));
            }
            all.sort(null);
            if (!all.equals(DECK)) throw new IllegalArgumentException("Invalid Sichuan deck");
        }
    }

    Deal deal(int dealer, List<Tile> order) {
        if (dealer < 0 || dealer >= 4 || order.size() != DECK.size()) throw new IllegalArgumentException("Dealer or size");
        var hands = new ArrayList<List<Tile>>();
        for (int seat = 0; seat < 4; seat++) hands.add(new ArrayList<>());
        int index = 0;
        for (int batch : List.of(4, 4, 4, 1)) {
            for (int offset = 0; offset < 4; offset++) {
                hands.get(Math.floorMod(dealer - offset, 4)).addAll(order.subList(index, index + batch));
                index += batch;
            }
        }
        hands.get(dealer).add(order.get(index++));
        return new Deal(this, dealer, hands, order.subList(index, order.size()));
    }
}
