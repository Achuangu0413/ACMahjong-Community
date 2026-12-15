package com.achuanrorb.acmahjong;

import java.util.List;

interface TableRound {
    record Discard(int side,int position,String tile) {}
    int turn();
    int revision();
    List<String> hand(int side);
    Discard play(int side,int index,int expectedRevision);
    int sortKey(String id);
}
