package com.achuanrorb.acmahjong.core;

import java.util.List;
import org.junit.jupiter.api.Test;
import static com.achuanrorb.acmahjong.core.Tile.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static org.junit.jupiter.api.Assertions.*;

class BotTest {
    @Test void keepsGoldGroupsAndPair() {
        var hand = List.of(WAN1,WAN2,WAN3,TIAO5,TIAO5,TONG9,TONG1,TIAO7);
        assertEquals(TONG1, Bot.discard(hand,TONG9));
        assertEquals(TONG1, Bot.discard(hand.reversed(),TONG9));
    }

    @Test void winsBeforeCallingAndCanRobKong() {
        var hand = List.of(WAN1,WAN2,WAN3,WAN3);
        assertEquals(WIN, Bot.respond(hand,TONG9,WAN3,List.of(PUNG,CHOW_HIGH,WIN)));
        assertEquals(WIN, Bot.respond(hand,TONG9,WAN3,List.of(WIN)));
    }

    @Test void completesGroupsButPassesWhenItWouldBreakOne() {
        assertEquals(CHOW_MIDDLE, Bot.respond(List.of(WAN1,WAN3,TONG2,TIAO9),TONG9,WAN2,List.of(CHOW_MIDDLE)));
        assertEquals(PUNG, Bot.respond(List.of(WAN3,WAN3,TONG2,TIAO9),TONG9,WAN3,List.of(PUNG)));
        assertEquals(OPEN_KONG, Bot.respond(List.of(WAN3,WAN3,WAN3,TIAO9),TONG9,WAN3,List.of(PUNG,OPEN_KONG)));
        assertNull(Bot.respond(List.of(WAN1,WAN2,WAN3,TIAO5),TONG9,WAN4,List.of(CHOW_HIGH)));
    }
}
