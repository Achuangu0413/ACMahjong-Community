package com.achuanrorb.acmahjong.core;

import java.util.*;
import java.util.function.IntConsumer;

enum GuangzhouRules implements MahjongRules {
    INSTANCE;
    public String id() { return "guangdong"; }
    public String title() { return "广东麻将·广州鸡平胡"; }
    public List<Tile> deck() { return ThirteenTileHand.DECK; }
    public int handSize() { return 13; }
    public GameRound start(int dealer,List<Tile> order,IntConsumer flowerOwner) {
        return new GuangzhouRound(ThirteenTileDeal.deal(dealer,order));
    }
    public Dealer nextDealer(Settlement result) {
        return new Dealer(result.guangzhou().orElseThrow().nextDealer(),0);
    }
    public Settlement settle(GameRound game,int streak) {
        var result = ((GuangzhouRound)game).result().orElseThrow(() -> new IllegalStateException("round in progress"));
        return new Settlement(game.dealer(),0,Optional.empty(),Optional.empty(),0,0,0,0,Optional.of(result));
    }
    public Tile discard(List<Tile> hand,Tile gold) { return Bot.discard(hand,null); }
    public Round.Response respond(List<Tile> hand,Tile gold,Tile offered,List<Round.Response> legal) {
        return Bot.respond(hand,null,offered,legal);
    }
}
