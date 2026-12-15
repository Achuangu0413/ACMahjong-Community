package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.*;
import java.util.*;

/** Public settlement summary, without access to hidden hands or the wall. */
final class ScoreboardText {
    private ScoreboardText() {}

    static String signed(int value) { return value>0 ? "+"+value : Integer.toString(value); }

    static String detail(Settlement score,List<String> names) {
        if (score.sichuan().isPresent()) {
            var wins=score.sichuan().get().winners();
            return outcome(score)+(wins.isEmpty()?"":" · "+String.join("、",score.winningSeats().stream().map(s ->
                    names.get(s)+"×"+Collections.frequency(wins,s)).toList()));
        }
        if (score.guangzhou().isEmpty() || score.winningSeats().isEmpty()) return outcome(score);
        var g=score.guangzhou().orElseThrow();
        return outcome(score)+" · "+String.join("、",score.winningSeats().stream().map(s ->
                names.get(s)+" "+g.winners().get(s).title+" "+g.winners().get(s).points+"底分").toList());
    }

    static String outcome(Settlement score) {
        if (score.sichuan().isPresent()) return score.sichuan().get().exhausted()?"牌墙摸完 · 胡"+score.sichuan().get().winners().size()+"次":"血战到底 · 三家胡";
        if (score.guangzhou().isPresent()) {
            var g=score.guangzhou().get();
            return switch (g.source()) {
                case DRAW -> g.winners().containsValue(GuangzhouHand.Pattern.HEAVEN)?"天胡":"自摸";
                case DISCARD -> g.winners().size()>1?"一炮多响":"接炮";
                case REPLACEMENT -> "杠上开花 ×2";
                case ROB_KONG -> "抢杠胡 ×2";
                case EXHAUSTED -> "流局 · 保留杠分";
            };
        }
        if (score.winner().isEmpty()) return "流局";
        var w=score.winner().get();
        String type=switch (w.win()) {
            case DISCARD -> "接炮";
            case SELF_DRAW -> "自摸";
            case THREE_GOLD -> "三金倒";
            case GOLD_PAIR -> "金雀";
            case CLAIM_GOLD -> "抢金";
            case GOLD_TRIPLET -> "金龙";
        };
        String prefix=score.openingEvent().map(event -> switch (event) {
            case HEAVEN -> "天胡 · ";
            case CLAIM_GOLD -> w.win()==HandEvaluator.Win.CLAIM_GOLD ? "" : "抢金 · ";
            case THREE_GOLD -> "开局 · ";
        }).orElse("");
        return prefix+type+" ×"+w.win().multiplier();
    }

    static List<String> lines(Match match,List<String> names) {
        var history=match.history();
        if (history.isEmpty()) return List.of("本场尚无已结算的牌局。");
        var lines=new ArrayList<>(breakdown(match,names));
        lines.addAll(standings(match,names));
        if (!match.finished()) lines.add(nextDealer(match,names));
        return List.copyOf(lines);
    }

    static List<String> resultPages(Match match,List<String> names,boolean dissolved) {
        if (match.history().isEmpty()) return List.of("本场已解散 · 无已结算牌局");
        var pages=new ArrayList<String>();
        pages.add((dissolved?"已解散 · ":"")+String.join("\n",standings(match,names)));
        var details=breakdown(match,names);
        if (!match.finished()) details.add(nextDealer(match,names));
        pages.addAll(Shortcut.pages(details));
        return List.copyOf(pages);
    }

    private static String nextDealer(Match match,List<String> names) {
        return "下一局庄家："+names.get(match.dealer())+(match.history().getLast().guangzhou().isPresent() || match.history().getLast().sichuan().isPresent()?"":" · 连庄 "+match.streak()+" 次");
    }

    private static List<String> breakdown(Match match,List<String> names) {
        var history=match.history();
        var lines=new ArrayList<String>();
        var score=history.getLast();
        if (score.sichuan().isPresent()) {
            lines.add("第 "+history.size()+" / "+match.rounds()+" 局 · "+match.rules().title()+" · 庄 "+(score.dealer()+1));
            lines.add(detail(score,names));
            for (var payment:score.sichuan().get().payments())
                lines.add(names.get(payment.from())+" → "+names.get(payment.to())+"  "+payment.amount()+"分 · "+payment.reason());
        } else if (score.guangzhou().isPresent()) {
            lines.add("第 "+history.size()+" / "+match.rounds()+" 局 · 广州鸡平胡 · 庄 "+(score.dealer()+1));
            lines.add(detail(score,names));
        } else {
            lines.add("第 "+history.size()+" / "+match.rounds()+" 局  ·  庄 "+(score.dealer()+1)+"  ·  连庄 "+score.streak()+" 次");
            if (score.winner().isEmpty()) lines.add("流局 · 四家零分，留庄不加次");
            else {
                var winner=score.winner().get();
                lines.add(names.get(winner.seat())+"  ·  "+outcome(score));
                lines.add("底 3 + 金 "+score.goldCount()+" + 花 "+score.flowerPoints()+" + 明杠 "+score.openKongs()
                        +" + 暗杠 "+2*score.concealedKongs()+" + 连庄 "+2*score.streak());
                lines.add("每家支付："+score.base()+" × "+winner.win().multiplier()+" = "+score.payment());
            }
        }
        return lines;
    }

    private static List<String> standings(Match match,List<String> names) {
        var score=match.history().getLast();
        var lines=new ArrayList<String>();
        lines.add(match.finished()?"最终排名  ·  末局分差 / 总分":"座位  ·  本局分差 / 累计");
        var totals=match.totals();
        var seats=new ArrayList<>(List.of(0,1,2,3));
        if (match.finished()) seats.sort(Comparator.comparingInt(totals::get).reversed());
        int rank=1;
        for (int i=0;i<4;i++) {
            int seat=seats.get(i);
            if (i>0 && !totals.get(seat).equals(totals.get(seats.get(i-1)))) rank=i+1;
            lines.add((match.finished()?"第"+rank+"名  ":"")+names.get(seat)+"   "+signed(score.deltas().get(seat))+" / "+signed(totals.get(seat)));
        }
        return List.copyOf(lines);
    }
}
