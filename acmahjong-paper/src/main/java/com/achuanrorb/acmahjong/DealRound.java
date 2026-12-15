package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.*;
import java.util.*;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;

/** One table's private projection and single-use response batches. */
final class DealRound implements TableRound {
    record Drop(int side,String tile,String claim) {}
    private final List<Drop> drops=new ArrayList<>();
    List<Drop> drops() { return List.copyOf(drops); }
    private final List<Integer> flowerOrder=new ArrayList<>();
    List<Integer> flowerOrder() { return List.copyOf(flowerOrder); }
    MahjongRules rules() { return match.rules(); }
    int number() { return number; }
    private final Match match;
    private final int roll;
    int roll() { return roll; }
    private GameRound game;
    private SichuanOpening preparation;
    boolean preparing() { return preparation!=null; }
    SichuanTable prepare(int ticks) {
        if (!preparing()) throw new IllegalStateException("No pending opening");
        var seats=new HashSet<>(humans);
        seats.removeIf(this::managed);
        return new SichuanTable(preparation,seats,ticks,this);
    }
    void begin(SichuanOpening opening) {
        if (opening!=preparation || opening==null) throw new IllegalStateException("Wrong opening");
        game=match.begin(opening);
        preparation=null;
        refresh();
    }
    String missing(int seat) {
        return game instanceof SichuanRound sc?"缺"+"万筒条".charAt(sc.missing(seat).ordinal()):"";
    }
    boolean retired(int seat) { return game instanceof SichuanRound sc && sc.retired(seat); }
    int winCount(int seat) { return game instanceof SichuanRound sc?sc.winCount(seat):0; }
    private int notified;
    List<String> winNotices() {
        if (!(game instanceof SichuanRound sc)) return List.of();
        var lines=new ArrayList<String>();
        var seats=sc.winners();
        while (notified<seats.size()) {
            int i=notified++, seat=seats.get(i);
            lines.add((seat+1)+"号"+(sc.selfDraw(i)?"自摸":"胡")+name(sc.winTile(i))+" · "+
                    (sc.retired(seat)?"本局不再轮转":"第"+sc.winCount(seat)+"次胡牌"));
        }
        return lines;
    }
    boolean locked(int seat) { return game instanceof SichuanRound sc && sc.locked(seat); }
    List<Integer> winners() { return game instanceof SichuanRound sc ? sc.winners() : List.of(); }
    boolean legalSlot(int seat,int index) {
        if (!(game instanceof SichuanRound sc)) return true;
        if (seat!=turn() || index<0 || index>=hand(seat).size()) return false;
        if (sc.locked(seat)) return index==hand(seat).size()-1;
        var ids=game.hand(seat).stream().map(TileModels::id).toList();
        return sc.legalDiscard(seat,ids.indexOf(hand(seat).get(index)));
    }
    List<String> revealHand(int seat) {
        var row=new ArrayList<>(hand(seat));
        if (game instanceof SichuanRound sc) sc.claimedWinTile(seat).map(TileModels::id).ifPresent(row::add);
        return row;
    }
    private final int number;
    private Settlement result;
    private boolean advanced, dissolved;
    private final Set<Integer> humans;
    private final boolean bots;
    // Match-scoped, shared only with the next round at this table.
    private final int[] misses;
    private final List<List<String>> rows = new ArrayList<>();
    private static final List<String> ORDER = List.copyOf(TileModels.ids());
    private final Map<Integer,List<Choice>> menus=new HashMap<>();
    private final Map<Integer,Round.Response> responses=new HashMap<>();
    private String token, status;
    record Choice(String label,Round.Response response,Tile kong) {}

    DealRound(Match match,long seed) { this(match,seed,Set.of(),false); }
    DealRound(Match match,long seed,Set<Integer> humans) {
        this(match,seed,humans,true);
    }
    // The no-bot mode preserves the original fixed-discard diagnostics.
    DealRound(Match match,long seed,Set<Integer> humans,boolean bots) {
        this(match,seed,humans,bots,new int[4]);
    }
    private DealRound(Match match,long seed,Set<Integer> humans,boolean bots,int[] misses) {
        this.misses=misses;
        this.bots=bots;
        this.match=match;
        roll=Long.hashCode(seed);
        this.humans=Set.copyOf(humans);
        number=match.history().size()+1;
        if (rules() instanceof SichuanMode) {
            preparation=match.prepare(seed);
            token=UUID.randomUUID().toString();
            return;
        }
        game=match.start(rules().shuffled(seed),flowerOrder::add);
        refresh();
    }

    private void refresh() {
        token=UUID.randomUUID().toString();
        menus.clear();
        responses.clear();
        if (waiting()) {
            for (int s=0;s<4;s++) {
                if (!humans.contains(s) && !bots) continue;
                var options=new ArrayList<Choice>();
                for (var action:Round.Response.values()) if (game.canRespond(s,action))
                    options.add(new Choice(responseName(action),action,null));
                if (options.isEmpty()) continue;
                if (!manual(s)) {
                    botResponse(s,options);
                } else {
                    options.add(new Choice("过",null,null));
                    menus.put(s,List.copyOf(options));
                }
            }
            if (menus.isEmpty() && responses.isEmpty() && !game.resolve(Map.of(),revision())) throw new IllegalStateException("pass failed");
        }
        turnMenu();
        rows.clear();
        for (int s=0;s<4;s++) {
            var tiles=new ArrayList<>(game.hand(s));
            tiles.subList(0,tiles.size()-(s==turn() && game.hasDrawnTile()?1:0)).sort(null);
            rows.add(tiles.stream().map(TileModels::id).toList());
        }
        if (ended()) result=match.settle(game);
        status=describe();
    }

    private void turnMenu() {
        if (manual(turn())) {
            var options=new ArrayList<Choice>();
            if (game.selfWin().isPresent()) options.add(new Choice("自摸胡",Round.Response.WIN,null));
            for (Tile tile:new LinkedHashSet<>(game.hand(turn()))) if (game.canKong(turn(),tile)) {
                boolean hidden=Collections.frequency(game.hand(turn()),tile)==4;
                options.add(new Choice((hidden?"暗杠":"补杠")+name(tile),null,tile));
            }
            if (!options.isEmpty()) menus.put(turn(),List.copyOf(options));
        }
    }

    boolean managed(int seat) { return humans.contains(seat) && misses[seat]>=2; }
    boolean manual(int seat) { return humans.contains(seat) && !managed(seat); }

    private void botResponse(int seat,List<Choice> options) {
        var action=rules().respond(game.hand(seat),game.gold(),game.offeredTile().orElseThrow(),
                options.stream().map(Choice::response).filter(Objects::nonNull).toList());
        if (action!=null) responses.put(seat,action);
    }

    // Do not reopen an answered menu or resolve a batch during a discard flight.
    void takeOver(int seat) {
        if (!manual(seat)) return;
        misses[seat]=2;
        if (preparing()) return;
        var pending=menus.remove(seat);
        if (waiting() && pending!=null) botResponse(seat,pending);
    }

    boolean resume(int seat) {
        if (!managed(seat) || finished()) return false;
        misses[seat]=0;
        // A response already submitted by the bot stays in the current batch.
        if (!preparing() && turn()==seat) turnMenu();
        return true;
    }

    Set<Integer> expireResponses(String event) {
        if (!waiting() || !token.equals(event)) return Set.of();
        var pending=Set.copyOf(menus.keySet());
        for (int seat:pending) misses[seat]++;
        resolve(pending);
        return pending;
    }

    Discard expireDiscard(int seat,int expectedRevision) {
        if (seat!=turn() || !manual(seat) || revision()!=expectedRevision) return null;
        misses[seat]++;
        return Objects.requireNonNull(discard(seat,automaticSlot(),expectedRevision));
    }

    private record Hint(int revision, int selection, int started, List<String> pages) {}
    private final Hint[] hints=new Hint[4];

    String waitHint(int seat,int selection,int ticks) {
        if (dissolved || ended() || !manual(seat)) return "";
        if (seat!=turn()) selection=-1;
        else if (selection<0 || selection>=hand(seat).size()) {
            hints[seat]=null;
            return "";
        }
        Hint hint=hints[seat];
        if (hint==null || hint.revision()!=revision() || hint.selection()!=selection) {
            Tile discard=null;
            if (selection>=0) {
                String id=hand(seat).get(selection);
                discard=game.hand(seat).stream().filter(t -> TileModels.id(t).equals(id)).findFirst().orElseThrow();
            }
            var waits=game.visibleWaits(seat,discard);
            var pages=new ArrayList<String>();
            for (int i=0;i<waits.size();i+=2) {
                String title=discard==null ? "听" : "打"+name(discard)+"后听";
                if (waits.size()>2) title+="("+(i/2+1)+"/"+((waits.size()+1)/2)+")";
                var page=new StringJoiner("、",title+" ","");
                for (var count:waits.subList(i,Math.min(i+2,waits.size()))) {
                    var win=count.win();
                    page.add(name(win.tile())+(count.maximum()==0 ? "已见完" : "最多"+count.maximum()+"张"+
                            (win.discard()?"可接炮":"仅自摸")));
                }
                pages.add(page.toString());
            }
            hints[seat]=hint=new Hint(revision(),selection,ticks,pages);
        }
        return hint.pages().isEmpty()?"":hint.pages().get(((ticks-hint.started())/40)%hint.pages().size());
    }

    private static String name(Tile t) { return TileModels.label(TileModels.id(t)); }
    private String responseName(Round.Response action) {
        return switch (action) {
            case WIN -> game.phase()==ROB_KONG?"抢杠胡":"胡";
            case PUNG -> "碰";
            case OPEN_KONG -> "明杠";
            default -> {
                int start=game.offeredTile().orElseThrow().ordinal()-switch(action) {
                    case CHOW_LOW -> 0; case CHOW_MIDDLE -> 1; default -> 2;
                };
                yield "吃 "+name(Tile.values()[start])+"～"+name(Tile.values()[start+2]);
            }
        };
    }

    List<ActionRow.Key> actionKeys(int seat,int selection,boolean next) {
        var keys=new ArrayList<ActionRow.Key>();
        var choices=menu(seat);
        for (int i=0;i<choices.size();i++) {
            var c=choices.get(i);
            var kind=c.kong()!=null ? ActionRow.Kind.KONG : c.response()==null ? ActionRow.Kind.PASS : switch(c.response()) {
                case WIN -> ActionRow.Kind.WIN;
                case OPEN_KONG -> ActionRow.Kind.KONG;
                case PUNG -> ActionRow.Kind.PUNG;
                default -> ActionRow.Kind.CHOW;
            };
            String caption=c.label();
            if (kind==ActionRow.Kind.CHOW) {
                int start=game.offeredTile().orElseThrow().ordinal()%9+1-switch(c.response()) {
                    case CHOW_LOW -> 0; case CHOW_MIDDLE -> 1; default -> 2;
                };
                caption="吃 "+start+(start+1)+(start+2)+name(game.offeredTile().orElseThrow()).substring(1);
            }
            keys.add(new ActionRow.Key(caption,kind,i));
        }
        keys.sort(Comparator.comparing(ActionRow.Key::kind));
        if (selection>=0) keys.add(new ActionRow.Key("出牌",ActionRow.Kind.PLAY,-1));
        if (next) keys.add(new ActionRow.Key("下一局",ActionRow.Kind.NEXT,-1));
        return keys;
    }

    String token() { return token; }
    List<Choice> menu(int seat) { return menus.getOrDefault(seat,List.of()); }
    boolean waiting() { return !preparing() && !dissolved && (game.phase()==RESPOND || game.phase()==ROB_KONG); }
    boolean robbing() { return !preparing() && game.phase()==ROB_KONG; }
    boolean ended() { return dissolved || !preparing() && (game.phase()==WON || game.phase()==EXHAUSTED); }
    int actor() { return game.turn(); }
    String offered() { return TileModels.id(game.offeredTile().orElseThrow()); }
    List<Meld> melds(int seat) { return game.melds(seat); }
    int riverSize(int seat) { return game.river(seat).size(); }
    boolean drawn() { return game.hasDrawnTile(); }

    boolean chooseWin(int seat,String event) {
        if (!manual(seat)) return false;
        var choices=menu(seat);
        for (int i=0;i<choices.size();i++) {
            if (choices.get(i).response()==Round.Response.WIN) return choose(seat,event,i);
        }
        return false;
    }

    boolean choose(int seat,String event,int index) {
        if (!token.equals(event) || index<0 || index>=menu(seat).size()) return false;
        var choice=menu(seat).get(index);
        if (waiting()) {
            misses[seat]=0;
            menus.remove(seat);
            if (choice.response()!=null) responses.put(seat,choice.response());
            if (menus.isEmpty()) resolve();
        } else {
            boolean ok=choice.kong()!=null ? game.declareKong(seat,choice.kong(),revision())
                    : game.declareSelfWin(seat,revision());
            if (!ok) return false;
            misses[seat]=0;
            refresh();
        }
        return true;
    }

    void resolve() { resolve(Set.of()); }
    private void resolve(Set<Integer> timeouts) {
        int source=actor();
        boolean upgrade=robbing();
        String offer=offered();
        int before=riverSize(source);
        if (!waiting() || !(game instanceof SichuanRound sc ? sc.resolve(responses,revision(),timeouts) : game.resolve(responses,revision()))) throw new IllegalStateException("invalid batch");
        if (game.gold()==null && responses.containsValue(Round.Response.WIN)) {
            String claim=String.join("、",responses.entrySet().stream().filter(e -> e.getValue()==Round.Response.WIN)
                    .map(e -> (e.getKey()+1)+"号").sorted().toList())+(upgrade?"抢杠胡":"胡");
            var drop=new Drop(source,offer,claim);
            if (upgrade) drops.add(drop); else drops.set(drops.size()-1,drop);
        }
        // A taken tile is no longer part of the physical river.
        if (riverSize(source)<before) {
            int claimant=game.winner().map(Round.Winner::seat).orElse(game.turn());
            String action=switch (responses.get(claimant)) {
                case WIN -> "胡";
                case PUNG -> "碰";
                case OPEN_KONG -> "杠";
                default -> "吃";
            };
            var last=drops.getLast();
            drops.set(drops.size()-1,new Drop(source,last.tile(),(claimant+1)+"号"+action));
        }
        refresh();
    }

    public int turn() { return !preparing() && !dissolved && game.phase()==DISCARD ? game.turn() : -1; }
    public int revision() { return game.revision(); }
    public List<String> hand(int side) { return rows.get(side); }
    public int sortKey(String id) { return ORDER.indexOf(id); }
    String gold() { return game.gold()==null ? null : TileModels.id(game.gold()); }
    List<String> flowers(int side) { return game.flowers(side).stream().map(TileModels::id).toList(); }
    boolean claimed() { return game.openingWin().map(w -> w.event()==OpeningWin.Event.CLAIM_GOLD).orElse(false); }
    int dealer() { return game.dealer(); }
    List<Integer> totals() { return match.totals(); }
    String boardInfo() {
        return number+"/"+match.rounds()+"局 · 庄 "+(dealer()+1)+"号 · 墙 "+game.wallSize()+" / 留 "+game.reserve();
    }
    String status() { return status; }
    Settlement result() { return Objects.requireNonNull(result); }
    boolean finished() { return match.finished(); }
    boolean dissolved() { return dissolved; }
    void dissolve() {
        if (advanced || finished()) throw new IllegalStateException("inactive match");
        match.dissolve();
        dissolved=true;
        drops.clear();
        token=UUID.randomUUID().toString();
        menus.clear();
        responses.clear();
        rows.replaceAll(row -> List.of());
        status="已解散 · 已结算 "+match.history().size()+" 局";
    }
    List<String> resultPages(List<String> names) { return ScoreboardText.resultPages(match,names,dissolved); }
    List<String> scores(List<String> names) { return ScoreboardText.lines(match,names); }
    List<String> history(List<String> names) {
        var lines=new ArrayList<String>();
        lines.add(rules().title()+" · 本场战绩 · 分差依次为 1～4 号座位");
        for (var score:match.history()) {
            String winner=score.guangzhou().isPresent()?"":score.winner().map(w -> names.get(w.seat())+" ").orElse("");
            lines.add("第"+lines.size()+"局  "+winner+ScoreboardText.detail(score,names)+"  "+score.deltas());
        }
        lines.add("累计  "+match.totals());
        return List.copyOf(lines);
    }
    DealRound next(String event,long seed) {
        if (!ended() || advanced || !token.equals(event) || finished()) return null;
        advanced=true;
        return new DealRound(match,seed,humans,bots,misses);
    }
    private String describe() {
        String info=number+"/"+match.rounds()+"局 · 庄 "+(game.dealer()+1)+(rules() instanceof SichuanMode mode?" · "+mode.branch():gold()==null?" · 广州鸡平胡":" · 金 "+TileModels.label(gold()));
        if (ended()) return info+" · "+ScoreboardText.outcome(result());
        return info+" · 墙 "+game.wallSize()+" / 留 "+game.reserve();
    }

    public Discard play(int side,int index,int expectedRevision) {
        if (managed(side)) return null;
        var move=discard(side,index,expectedRevision);
        if (move!=null) misses[side]=0;
        return move;
    }

    private Discard discard(int side,int index,int expectedRevision) {
        if (side<0 || side!=turn() || expectedRevision!=revision() || index<0 || index>=hand(side).size()) return null;
        String id=hand(side).get(index);
        if (id.equals(gold()) || !legalSlot(side,index)) return null;
        var original=game.hand(side);
        int slot=index==original.size()-1 && drawn() ? index : original.stream().map(TileModels::id).toList().indexOf(id);
        if (!game.discard(side,slot,expectedRevision)) return null;
        drops.add(new Drop(side,id,""));
        var result=new Discard(side,game.river(side).size()-1,id);
        refresh();
        return result;
    }

    boolean botOnlyResponse() { return waiting() && menus.isEmpty(); }

    // A win or kong changes the projection without starting a discard animation.
    Discard botTurn(int expectedRevision) {
        int seat=turn();
        if (!bots || seat<0 || manual(seat) || revision()!=expectedRevision)
            throw new IllegalStateException("invalid bot turn");
        if (game.declareSelfWin(seat,expectedRevision)) {
            refresh();
            return null;
        }
        var hand=game.hand(seat);
        for (Tile tile:hand) if (game.declareKong(seat,tile,expectedRevision)) {
            refresh();
            return null;
        }
        String id=TileModels.id(game instanceof SichuanRound sc ? sc.automaticDiscard() : rules().discard(hand,game.gold()));
        return Objects.requireNonNull(discard(seat,hand(seat).lastIndexOf(id),expectedRevision));
    }

    int automaticSlot() {
        var row=hand(turn());
        for (int i=row.size()-1;i>=0;i--) if (!row.get(i).equals(gold()) && legalSlot(turn(),i)) return i;
        throw new IllegalStateException("no legal discard");
    }
}
