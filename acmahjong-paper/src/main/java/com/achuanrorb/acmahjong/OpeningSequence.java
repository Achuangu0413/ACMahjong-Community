package com.achuanrorb.acmahjong;

import java.util.List;

/** Public choreography only. No hand, draw, random generator or rule decisions. */
final class OpeningSequence {
    static final int LAND=24, DEAL=36, FLOWERS=72;
    final int dealer, first, second, goldAt, end;
    final List<Integer> flowers;
    int age;
    final int size;

    OpeningSequence(DealRound deal) {
        dealer=deal.dealer();
        size=deal.rules().handSize();
        flowers=deal.flowerOrder();
        // Count from seat 1 in play order. Encode, never select, the engine's dealer.
        int sum=5+Math.floorMod(-dealer,4);
        int low=Math.max(1,sum-6), high=Math.min(6,sum-1);
        first=low+Math.floorMod(deal.roll(),high-low+1);
        second=sum-first;
        goldAt=deal.gold()==null ? -1 : FLOWERS+flowers.size()+4;
        end=goldAt<0 ? FLOWERS : goldAt+12;
    }

    int batch() { return age>=DEAL && age<=DEAL+32 && age%2==0 ? (age-DEAL)/2 : -1; }
    int seat(int batch) { return Math.floorMod(dealer-batch,4); }
    int start(int batch) { return Math.min(size,batch/4*4); }
    int limit(int batch) { return batch==16 ? size+1 : Math.min(size,start(batch)+4); }
    String stage() {
        if (age<LAND) return "掷骰";
        if (age<DEAL) return first+" + "+second+" 点 · "+(dealer+1)+"号坐庄";
        if (age<FLOWERS) return "发牌 · 庄家 "+(dealer+1)+"号";
        if (age<goldAt) return "补花 · "+Math.min(age-FLOWERS+1,flowers.size())+"/"+flowers.size();
        return "开金";
    }
}
