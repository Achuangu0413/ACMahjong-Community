package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.*;
import com.achuanrorb.acmahjong.core.SichuanOpening.*;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;
import java.util.*;

/** Simultaneous private actions before the first discard. Slot indices refer to sorted faces. */
final class SichuanTable implements TableRound {
    final SichuanOpening opening;
    final DealRound deal;
    private final int duration;
    private int remaining, revision;
    private final Set<Integer> manual;
    private final List<List<Integer>> slots=new ArrayList<>();
    private final List<List<String>> rows=new ArrayList<>();

    SichuanTable(SichuanOpening opening,Set<Integer> humans,int ticks) {
        this(opening,humans,ticks,null);
    }
    SichuanTable(SichuanOpening opening,Set<Integer> humans,int ticks,DealRound deal) {
        this.deal=deal;
        this.opening=opening;
        duration=ticks;
        manual=new HashSet<>(humans);
        resetPhase();
    }
    private void resetPhase() {
        revision++;
        remaining=duration;
        slots.clear();
        rows.clear();
        for (int seat=0;seat<4;seat++) {
            var hand=opening.view(seat).hand();
            var indices=java.util.stream.IntStream.range(0,hand.size()).boxed().sorted(Comparator.comparing(hand::get)).toList();
            slots.add(indices);
            rows.add(indices.stream().map(hand::get).map(TileModels::id).toList());
        }
    }
    public int turn() { return -1; }
    public int revision() { return revision; }
    public List<String> hand(int seat) { return rows.get(seat); }
    public Discard play(int seat,int index,int expected) { return null; }
    public int sortKey(String id) { return List.copyOf(TileModels.ids()).indexOf(id); }
    int seconds() { return (remaining+19)/20; }
    void away(int seat) { manual.remove(seat); if (deal!=null) deal.takeOver(seat); }
    void resume(int seat) { manual.add(seat); if (deal!=null) deal.resume(seat); }
    String stage() {
        return switch (opening.phase()) {
            case EXCHANGE -> "换三张 · "+switch (opening.direction()) {
                case NEXT -> "逆时针";
                case PREVIOUS -> "顺时针";
                case OPPOSITE -> "对家";
            };
            case MISSING_SUIT -> "定缺";
            case READY -> "定缺完成";
        };
    }
    Set<Integer> raised(int seat) {
        var selected=opening.view(seat).selected();
        var result=new HashSet<Integer>();
        for (int index:selected) result.add(slots.get(seat).indexOf(index));
        return Set.copyOf(result);
    }
    List<ActionRow.Key> keys(int seat) {
        var view=opening.view(seat);
        if (view.confirmed()) return List.of();
        if (opening.phase()==Phase.EXCHANGE) return view.selected().size()==3 ?
                List.of(new ActionRow.Key("确认换牌",ActionRow.Kind.SELECTED,0)) : List.of();
        return List.of(new ActionRow.Key("缺万",ActionRow.Kind.MODE,0),new ActionRow.Key("缺筒",ActionRow.Kind.MODE,1),
                new ActionRow.Key("缺条",ActionRow.Kind.MODE,2));
    }
    String prompt(int seat) {
        var view=opening.view(seat);
        if (view.confirmed()) return (view.missing()==null?"已确认换牌":"已定缺"+"万筒条".charAt(view.missing().ordinal()))
                +(opening.phase()==Phase.READY?"":" · 等待其他玩家");
        return opening.phase()==Phase.EXCHANGE ? stage()+" · 同花色 "+view.selected().size()+"/3" : "请选择缺门";
    }
    boolean toggle(int seat,View token,int slot) {
        return manual.contains(seat) && slot>=0 && slot<slots.get(seat).size()
                && opening.toggle(seat,token,slots.get(seat).get(slot));
    }
    boolean press(int seat,View token,int button) {
        if (!manual.contains(seat) || button<0 || button>=keys(seat).size()) return false;
        var phase=opening.phase();
        boolean accepted=phase==Phase.EXCHANGE ? opening.confirm(seat,token) : opening.choose(seat,token,Suit.values()[button]);
        if (phase!=opening.phase()) resetPhase();
        return accepted;
    }
    void tick() {
        var phase=opening.phase();
        if (phase==Phase.READY) return;
        remaining--;
        for (int seat=0;seat<4;seat++) {
            if (remaining<=0 || !manual.contains(seat)) opening.automatic(seat,opening.view(seat));
            if (opening.phase()!=phase) { resetPhase(); break; }
        }
    }
}
