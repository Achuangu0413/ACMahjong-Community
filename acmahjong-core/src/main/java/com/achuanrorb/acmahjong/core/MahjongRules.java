package com.achuanrorb.acmahjong.core;

import java.util.*;
import java.util.function.IntConsumer;

/** Stateless rules selected before the first deal. Only released modes belong in available(). */
public interface MahjongRules {
    static List<MahjongRules> available() { return List.of(FuzhouRules.INSTANCE,GuangzhouRules.INSTANCE,SichuanMode.BATTLE,SichuanMode.FLOW); }
    static MahjongRules standard() { return FuzhouRules.INSTANCE; }
    static Optional<MahjongRules> find(String id) {
        return available().stream().filter(r -> r.id().equals(id)).findFirst();
    }

    String id();
    String title();
    List<Tile> deck();
    int handSize();
    default List<Tile> shuffled(long seed) {
        var order=new ArrayList<>(deck());
        Collections.shuffle(order,new Random(seed));
        return List.copyOf(order);
    }
    GameRound start(int dealer,List<Tile> order,IntConsumer flowerOwner);
    record Dealer(int seat,int streak) {}
    Dealer nextDealer(Settlement result);
    Settlement settle(GameRound round,int streak);
    Tile discard(List<Tile> hand,Tile gold);
    Round.Response respond(List<Tile> hand,Tile gold,Tile offered,List<Round.Response> legal);

    // Only the player's own tiles and public context. Remaining counts belong to the view.
    record Wait(Tile tile,boolean selfDraw,boolean discard) {}
}
