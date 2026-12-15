package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.SichuanRound.Source;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;

/** Select the highest scoring valid decomposition before applying the three-fan cap. */
final class SichuanFan {
    private SichuanFan() {}
    record Value(int fan,String description) {
        int points() { return 1 << Math.min(3,fan); }
    }
    private static boolean end(Tile tile) { return tile.ordinal()%9==0 || tile.ordinal()%9==8; }
    static Value evaluate(List<Tile> hand,List<Meld> groups,Suit missing,Source source,boolean last,int revision) {
        var shapes=SichuanHand.candidates(hand,groups,missing);
        if (!shapes.complete()) throw new IllegalArgumentException("Incomplete hand");
        if (source==Source.DRAW && revision==1) return new Value(3,"天胡");
        if (source==Source.DISCARD_WIN && revision==2) return new Value(3,"地胡");
        var all=new ArrayList<>(hand);
        for (var meld:groups) all.addAll(meld.tiles());
        int roots=(int)all.stream().distinct().filter(t -> Collections.frequency(all,t)==4).count();
        int best=-1;
        String name="";
        if (shapes.sevenPairs()) {
            best=2; // The first root is included by the common root count below.
            name=roots>0?"龙七对":"七对";
        }
        for (var shape:shapes.standard()) {
            int fan=0;
            var labels=new ArrayList<String>();
            if (shape.sequenceStarts().isEmpty()) {
                if (all.stream().allMatch(t -> t.ordinal()%9%3==1)) { fan=3; labels.add("将对"); }
                else if (hand.size()==2) { fan=2; labels.add("金钩钓"); }
                else { fan=1; labels.add("碰碰胡"); }
            }
            if (end(shape.pair()) && shape.triplets().stream().allMatch(SichuanFan::end)
                    && groups.stream().allMatch(m -> end(m.tiles().getFirst()))
                    && shape.sequenceStarts().stream().allMatch(t -> t.ordinal()%9==0 || t.ordinal()%9==6)) {
                fan+=2;
                labels.add("幺九");
            }
            if (fan>best) {
                best=fan;
                name=String.join("·",labels);
            }
        }
        if (name.equals("龙七对")) { roots--; best++; }
        var labels=new ArrayList<String>();
        if (!name.isEmpty()) labels.add(name);
        if (all.stream().map(Suit::of).distinct().count()==1) { labels.add("清一色"); best+=2; }
        if (roots>0) { labels.add(roots+"根"); best+=roots; }
        if (source==Source.REPLACEMENT) { labels.add("杠上花"); best++; }
        if (source==Source.AFTER_KONG) { labels.add("杠上炮"); best++; }
        if (source==Source.ROBBED) { labels.add("抢杠胡"); best++; }
        if (last && (source==Source.DRAW || source==Source.REPLACEMENT)) { labels.add("海底捞月"); best++; }
        return new Value(best,labels.isEmpty()?"平胡":String.join("·",labels));
    }
}
