package com.achuanrorb.acmahjong.core;

import java.util.*;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;

/** Choose only from the player's hand and legal actions supplied by the round. */
final class SichuanBot {
    private SichuanBot() {}
    static int discard(List<Tile> hand, Suit missing) {
        for (int i=0;i<hand.size();i++) if (Suit.of(hand.get(i))==missing) return i;
        return hand.indexOf(Bot.discard(hand,null));
    }
    static Round.Response respond(List<Round.Response> legal) {
        for (var action:List.of(Round.Response.WIN,Round.Response.OPEN_KONG,Round.Response.PUNG))
            if (legal.contains(action)) return action;
        return null;
    }
}
