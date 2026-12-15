package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.SichuanRound.*;

/** A transfer is recorded once, with both sides. No dependency on the order of response maps. */
public record SichuanScore(List<Integer> winners, List<Payment> payments, int nextDealer, boolean exhausted) {
    public record Payment(int from,int to,int amount,String reason) {
        public Payment {
            if (from==to || from<0 || from>3 || to<0 || to>3 || amount<=0) throw new IllegalArgumentException("Invalid transfer");
        }
    }
    public SichuanScore {
        winners=List.copyOf(winners);
        payments=List.copyOf(payments);
    }
    public List<Integer> deltas() {
        int[] result=new int[4];
        for (var p:payments) {
            result[p.from]-=p.amount;
            result[p.to]+=p.amount;
        }
        return Arrays.stream(result).boxed().toList();
    }
    static SichuanScore settle(SichuanRound r) {
        boolean exhausted=r.phase()==Round.Phase.EXHAUSTED;
        if (!exhausted && r.phase()!=Round.Phase.WON) throw new IllegalStateException("round in progress");
        var calls=new TreeMap<Integer,Integer>();
        var pigs=new TreeSet<Integer>();
        if (exhausted && r.active().size()>1) for (int seat:r.active()) {
            if (r.winCount(seat)>0) continue;
            var missing=r.missing(seat);
            var hand=r.hand(seat);
            if (hand.stream().anyMatch(t -> SichuanRules.Suit.of(t)==missing)) { pigs.add(seat); continue; }
            int max=0;
            for (Tile t:SichuanHand.waits(hand,r.melds(seat),missing)) {
                var full=new ArrayList<>(hand);
                full.add(t);
                max=Math.max(max,SichuanFan.evaluate(full,r.melds(seat),missing,null,false,0).points());
            }
            calls.put(seat,max);
        }
        return calculate(r.dealer(),r.wins(),r.kongs(),exhausted,pigs,calls);
    }
    static SichuanScore calculate(int dealer,List<Win> wins,List<Kong> kongs,boolean exhausted,
                                  Set<Integer> pigs,Map<Integer,Integer> calls) {
        var ledger=new ArrayList<Payment>();
        var refunds=new ArrayList<Payment>();
        int next=dealer;
        if (!wins.isEmpty()) {
            var first=wins.getFirst();
            next=wins.size()>1 && wins.get(1).revision()==first.revision()?first.actor():first.seat();
        }
        int index=0;
        for (var k:kongs) {
            while (index<wins.size() && wins.get(index).revision()<k.revision()) postWin(ledger,wins.get(index++));
            var income=new ArrayList<Payment>();
            var kind=k.meld().kind();
            if (kind==Meld.Kind.OPEN_KONG) income.add(new Payment(k.meld().fromSeat(),k.seat(),2,"明杠"));
            else for (int seat:new TreeSet<>(k.active())) if (seat!=k.seat()) {
                boolean concealed=kind==Meld.Kind.CONCEALED_KONG;
                income.add(new Payment(seat,k.seat(),concealed?2:1,concealed?"暗杠":"补杠"));
            }
            ledger.addAll(income);
            // The immediate discard and its resolution consume two revisions. A later kong supersedes this one.
            var receivers=wins.stream().filter(w -> w.revision()==k.revision()+2 && w.actor()==k.seat()
                    && w.source()==Source.AFTER_KONG).toList();
            if (!receivers.isEmpty()) {
                int total=income.stream().mapToInt(Payment::amount).sum(), n=receivers.size();
                for (int i=0;i<n;i++) {
                    int share=total/n+(i<total%n?1:0);
                    if (share>0) ledger.add(new Payment(k.seat(),receivers.get(i).seat(),share,"呼叫转移"));
                }
            } else if (exhausted && (pigs.contains(k.seat()) || calls.getOrDefault(k.seat(),-1)==0)) {
                for (var p:income) refunds.add(new Payment(p.to,p.from,p.amount,"退税"));
            }
        }
        while (index<wins.size()) postWin(ledger,wins.get(index++));
        if (exhausted) {
            for (int pig:pigs) for (int s=0;s<4;s++) if (!pigs.contains(s)) ledger.add(new Payment(pig,s,8,"查花猪"));
            calls.forEach((payer,value) -> {
                if (value==0) calls.forEach((receiver,max) -> {
                    if (max>0) ledger.add(new Payment(payer,receiver,max,"查大叫"));
                });
            });
            ledger.addAll(refunds);
        }
        return new SichuanScore(wins.stream().map(Win::seat).toList(),ledger,next,exhausted);
    }
    private static void postWin(List<Payment> ledger,Win w) {
        boolean draw=w.actor()==w.seat();
        int points=w.value().points()+(draw?1:0);
        String name=(draw?"自摸":"接炮")+"·"+w.value().description()+" "+Math.min(w.value().fan(),3)+"番"+(draw?"+底":"");
        for (int seat:new TreeSet<>(w.active())) if (seat!=w.seat() && (draw || seat==w.actor()))
            ledger.add(new Payment(seat,w.seat(),points,name));
    }
}
