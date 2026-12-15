package com.achuanrorb.acmahjong.core;

import java.util.*;
import java.util.function.IntConsumer;

public enum SichuanMode implements MahjongRules {
    BATTLE(SichuanRules.BLOOD_BATTLE,"sichuan","血战到底"),
    FLOW(SichuanRules.BLOOD_FLOW,"blood_flow","血流成河");
    final SichuanRules mode;
    private final String id,branch;
    SichuanMode(SichuanRules mode,String id,String branch) { this.mode=mode; this.id=id; this.branch=branch; }
    public String id() { return id; }
    public String title() { return "四川麻将·"+branch; }
    public String branch() { return branch; }
    public List<Tile> deck() { return SichuanRules.DECK; }
    public int handSize() { return 13; }

    // Fixed-order replays complete both pre-play stages automatically. Tables use Match.prepare/begin.
    public GameRound start(int dealer,List<Tile> order,IntConsumer flowerOwner) {
        var deal=mode.deal(dealer,order);
        int hash=1;
        for (var t:order) hash=31*hash+t.ordinal();
        var opening=new SichuanOpening(deal,SichuanOpening.Direction.values()[Math.floorMod(hash,3)]);
        while (opening.phase()!=SichuanOpening.Phase.READY)
            for (int seat=0;seat<4;seat++) opening.automatic(seat,opening.view(seat));
        return new SichuanRound(opening.ready());
    }
    public Dealer nextDealer(Settlement result) { return new Dealer(result.sichuan().orElseThrow().nextDealer(),0); }
    public Settlement settle(GameRound game,int streak) {
        var result=SichuanScore.settle((SichuanRound)game);
        return new Settlement(game.dealer(),0,Optional.empty(),Optional.empty(),0,0,0,0,Optional.empty(),Optional.of(result));
    }
    public Tile discard(List<Tile> hand,Tile gold) { return Bot.discard(hand,null); }
    public Round.Response respond(List<Tile> hand,Tile gold,Tile offered,List<Round.Response> legal) {
        return SichuanBot.respond(legal);
    }
}
