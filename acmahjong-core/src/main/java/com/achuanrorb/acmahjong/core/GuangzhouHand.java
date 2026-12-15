package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.GuangzhouHand.Pattern.*;

/** ACMahjong's three-fan Guangzhou profile. Only the best interpretation scores. */
public final class GuangzhouHand {
    private GuangzhouHand() {}
    public enum Pattern {
        CHICKEN("鸡胡",1), FLAT("平胡",2), TRIPLETS("碰碰胡",4), MIXED("混一色",4),
        MIXED_TRIPLETS("混碰",8), PURE("清一色",8), MIXED_TERMINALS("混幺九",8),
        SMALL_DRAGONS("小三元",8), SMALL_WINDS("小四喜",8), PURE_TRIPLETS("清碰",16),
        TERMINALS("清幺九",16), HONORS("字一色",16), DRAGONS("大三元",16), WINDS("大四喜",16),
        NINE_GATES("九莲宝灯",32), ORPHANS("十三幺",32), FOUR_KONGS("十八罗汉",32),
        HEAVEN("天胡",32), EARTH("地胡",32);
        public final String title;
        public final int points;
        Pattern(String title, int points) { this.title = title; this.points = points; }
    }
    private static final Set<Tile> ENDS = EnumSet.of(WAN1,WAN9,TONG1,TONG9,TIAO1,TIAO9);
    private static final Set<Tile> DRAGON_TILES = EnumSet.range(RED, WHITE);
    private static final Set<Tile> WIND_TILES = EnumSet.range(EAST, NORTH);

    static Optional<Pattern> best(List<Tile> hand, List<Meld> melds) {
        var shapes = ThirteenTileHand.shapes(hand, melds);
        var faces = EnumSet.noneOf(Tile.class);
        faces.addAll(hand);
        for (var meld : melds) faces.addAll(meld.tiles());
        boolean endsOnly = faces.stream().allMatch(t -> ENDS.contains(t) || t.ordinal() >= EAST.ordinal());
        if (melds.isEmpty() && endsOnly && faces.size() == 13) return Optional.of(ORPHANS);
        if (shapes.isEmpty()) return Optional.empty();
        long suits = faces.stream().filter(t -> t.ordinal() < EAST.ordinal()).map(t -> t.ordinal()/9).distinct().count();
        boolean honors = faces.stream().anyMatch(t -> t.ordinal() >= EAST.ordinal());
        boolean pure = suits == 1 && !honors;
        if (pure && melds.isEmpty() && faces.size() == 9 && Collections.frequency(hand, faces.iterator().next()) >= 3
                && Collections.frequency(hand, Collections.max(faces)) >= 3) return Optional.of(NINE_GATES);
        var options = EnumSet.of(CHICKEN);
        if (suits == 0) options.add(HONORS);
        if (suits == 1) options.add(pure ? PURE : MIXED);
        if (endsOnly && suits > 0) options.add(honors ? MIXED_TERMINALS : TERMINALS);
        if (melds.size() == 4 && melds.stream().allMatch(m -> m.tiles().size() == 4)) options.add(FOUR_KONGS);
        for (var shape : shapes) {
            var sets = EnumSet.noneOf(Tile.class);
            sets.addAll(shape.triplets());
            for (var m : melds) if (m.kind() != Meld.Kind.CHOW) sets.add(m.tiles().getFirst());
            if (sets.isEmpty()) options.add(FLAT);
            if (sets.size() == 4) options.add(pure ? PURE_TRIPLETS : suits == 1 ? MIXED_TRIPLETS : TRIPLETS);
            if (sets.containsAll(DRAGON_TILES)) options.add(DRAGONS);
            if (sets.containsAll(WIND_TILES)) options.add(WINDS);
            sets.add(shape.pair());
            if (sets.containsAll(DRAGON_TILES)) options.add(SMALL_DRAGONS);
            if (sets.containsAll(WIND_TILES)) options.add(SMALL_WINDS);
        }
        return options.stream().max(Comparator.comparingInt((Pattern p) -> p.points).thenComparingInt(Enum::ordinal));
    }

    static List<Tile> waits(List<Tile> before, List<Meld> melds) {
        var result = new ArrayList<>(ThirteenTileHand.waits(before, melds));
        if (melds.isEmpty() && before.stream().allMatch(t -> ENDS.contains(t) || t.ordinal() >= EAST.ordinal())) {
            var faces = EnumSet.copyOf(before);
            if (faces.size() >= 12) for (Tile tile : EnumSet.range(WAN1, WHITE)) {
                if ((ENDS.contains(tile) || tile.ordinal() >= EAST.ordinal()) && (faces.size() == 13 || !faces.contains(tile)))
                    result.add(tile);
            }
        }
        return List.copyOf(result);
    }
}
