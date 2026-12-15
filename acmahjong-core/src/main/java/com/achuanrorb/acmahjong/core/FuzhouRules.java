package com.achuanrorb.acmahjong.core;

import java.util.*;
import java.util.function.IntConsumer;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;

enum FuzhouRules implements MahjongRules {
    INSTANCE;
    private final List<Tile> deck=Tile.deck();
    public String id() { return "fuzhou"; }
    public String title() { return "福州麻将"; }
    public List<Tile> deck() { return deck; }
    public int handSize() { return 16; }
    public Round start(int dealer,List<Tile> order,IntConsumer flowerOwner) {
        return new Round(Opening.deal(dealer,order,flowerOwner),this);
    }
    public Optional<OpeningWin> openingWin(Opening opening) { return OpeningWin.decide(opening); }
    public Dealer nextDealer(Settlement result) {
        if (result.winner().isEmpty()) return new Dealer(result.dealer(),result.streak());
        if (result.winner().get().seat()==result.dealer()) return new Dealer(result.dealer(),result.streak()+1);
        return new Dealer((result.dealer()+3)%4,0);
    }
    public Optional<Win> evaluate(List<Tile> before,int melds,Tile incoming,Tile gold,Source source) {
        return HandEvaluator.evaluate(before,melds,incoming,gold,source);
    }
    public Settlement settle(GameRound round,int streak) { return Settlement.calculate((Round)round,streak); }
    public Tile discard(List<Tile> hand,Tile gold) { return Bot.discard(hand,gold); }
    public Round.Response respond(List<Tile> hand,Tile gold,Tile offered,List<Round.Response> legal) {
        return Bot.respond(hand,gold,offered,legal);
    }
    public List<Wait> waits(List<Tile> before,int melds,Tile gold) {
        var result=new ArrayList<Wait>();
        for (Tile tile:Tile.values()) {
            if (tile.isFlower()) continue;
            int known=Collections.frequency(before,tile)+(tile==gold?1:0);
            if (known>=tile.copies()) continue;
            boolean draw=evaluate(before,melds,tile,gold,Source.DRAW).isPresent();
            boolean claim=tile!=gold && evaluate(before,melds,tile,gold,Source.DISCARD).isPresent();
            if (draw || claim) result.add(new Wait(tile,draw,claim));
        }
        return List.copyOf(result);
    }
}
