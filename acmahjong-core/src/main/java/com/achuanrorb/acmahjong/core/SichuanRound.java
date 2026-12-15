package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;
import com.achuanrorb.acmahjong.core.SichuanRules.Suit;

/** Both branches share claims and scoring events. Only battle removes winners from rotation. */
public final class SichuanRound implements GameRound {
    enum Source { DRAW, DISCARD_WIN, REPLACEMENT, AFTER_KONG, ROBBED }
    record Win(int revision, int actor, int seat, Tile tile, Source source, Set<Integer> active, SichuanFan.Value value) {}
    record Kong(int revision, int seat, Meld meld, Set<Integer> active) {}
    private final List<Win> wins = new ArrayList<>();
    private final List<Kong> kongs = new ArrayList<>();
    private final Set<Integer> active = new HashSet<>(Set.of(0,1,2,3));
    private final List<List<Tile>> hands = new ArrayList<>(), rivers = new ArrayList<>();
    private final List<List<Meld>> groups = new ArrayList<>();
    private final List<Suit> missing;
    private final Deque<Tile> wall;
    private final int dealer;
    private final boolean flow;
    private final int[] winCounts=new int[4];
    public boolean locked(int seat) { return flow && winCounts[seat]>0; }
    public int winCount(int seat) { return winCounts[seat]; }
    public List<Tile> setAside() {
        if (!flow) return List.of();
        return wins.stream().filter(w -> w.actor()==w.seat()).map(Win::tile).toList();
    }
    private int turn, revision, pending = -1;
    private Round.Phase phase = DISCARD;
    private final boolean[] passed = new boolean[4];
    public Suit missing(int seat) { return missing.get(seat); }
    public boolean retired(int seat) { return !active.contains(seat); }
    public Tile automaticDiscard() { return locked(turn)?hands.get(turn).getLast():hands.get(turn).get(SichuanBot.discard(hands.get(turn),missing.get(turn))); }
    public Tile winTile(int index) { return wins.get(index).tile(); }
    public boolean selfDraw(int index) { return wins.get(index).seat()==wins.get(index).actor(); }
    public List<Integer> winners() { return wins.stream().map(Win::seat).toList(); }
    public Optional<Tile> claimedWinTile(int seat) {
        return wins.stream().filter(w -> w.seat()==seat && (flow || w.actor()!=seat)).map(Win::tile).findFirst();
    }
    private boolean drawn = true, replacement;

    SichuanRound(SichuanOpening.Ready ready) {
        var deal = ready.deal();
        flow=!deal.mode().retireAfterWin;
        if (ready.missing().size()!=4) throw new IllegalArgumentException("Missing suits required");
        dealer = turn = deal.dealer();
        missing = ready.missing();
        wall = new ArrayDeque<>(deal.wall());
        for (var row : deal.hands()) {
            hands.add(new ArrayList<>(row));
            rivers.add(new ArrayList<>());
            groups.add(new ArrayList<>());
        }
    }

    List<Win> wins() { return List.copyOf(wins); }
    List<Kong> kongs() { return List.copyOf(kongs); }
    Set<Integer> active() { return Set.copyOf(active); }
    public int dealer() { return dealer; }
    public int turn() { return turn; }
    public int revision() { return revision; }
    public Round.Phase phase() { return phase; }
    public int wallSize() { return wall.size(); }
    public List<Tile> wall() { return List.copyOf(wall); }
    public List<Tile> hand(int seat) { return List.copyOf(hands.get(seat)); }
    public List<Tile> river(int seat) { return List.copyOf(rivers.get(seat)); }
    public List<Meld> melds(int seat) { return List.copyOf(groups.get(seat)); }
    public boolean hasDrawnTile() { return phase==DISCARD && drawn; }
    public Optional<Tile> offeredTile() {
        return switch (phase) {
            case RESPOND -> Optional.of(rivers.get(turn).getLast());
            case ROB_KONG -> Optional.of(groups.get(turn).get(pending).tiles().getFirst());
            default -> Optional.empty();
        };
    }
    public boolean legalDiscard(int seat, int index) {
        return phase==DISCARD && seat==turn && (!locked(seat) || index==hands.get(seat).size()-1) && SichuanHand.canDiscard(hands.get(seat),index,missing.get(seat));
    }
    public boolean discard(int seat,int index,int rev) {
        if (revision!=rev || !legalDiscard(seat,index)) return false;
        rivers.get(seat).add(hands.get(seat).remove(index));
        phase=RESPOND;
        revision++;
        return true;
    }
    private Optional<SichuanHand.Candidates> win(int seat,List<Tile> row) {
        var result=SichuanHand.candidates(row,groups.get(seat),missing.get(seat));
        return result.complete()?Optional.of(result):Optional.empty();
    }
    public Optional<SichuanHand.Candidates> selfWin() {
        return hasDrawnTile()?win(turn,hands.get(turn)):Optional.empty();
    }
    public Optional<SichuanHand.Candidates> discardWin(int seat) {
        if (!active.contains(seat) || passed[seat] || seat==turn || offeredTile().isEmpty()) return Optional.empty();
        var row=new ArrayList<>(hands.get(seat));
        row.add(offeredTile().orElseThrow());
        return win(seat,row);
    }
    public boolean declareSelfWin(int seat,int rev) {
        if (revision!=rev || seat!=turn || selfWin().isEmpty()) return false;
        revision++;
        recordWins(Set.of(seat),hands.get(seat).getLast(),replacement?Source.REPLACEMENT:Source.DRAW);
        return true;
    }
    private void recordWins(Set<Integer> winners, Tile tile, Source source) {
        var participants=active();
        for (int i=0;i<4;i++) {
            int seat=Math.floorMod(turn-i,4);
            if (!winners.contains(seat)) continue;
            var row=new ArrayList<>(hands.get(seat));
            if (seat!=turn) row.add(tile);
            var value=SichuanFan.evaluate(row,groups.get(seat),missing.get(seat),source,wall.isEmpty(),revision);
            winCounts[seat]++;
            wins.add(new Win(revision,turn,seat,tile,source,participants,value));
        }
        if (flow) {
            // Keep the original thirteen-tile wait. Claimed discards stay in their source river.
            if (winners.contains(turn)) hands.get(turn).removeLast();
            advance(turn);
            return;
        }
        active.removeAll(winners);
        if (active.size()==1) phase=WON;
        else advance(winners.size()==1?winners.iterator().next():turn);
    }
    private void advance(int from) {
        do { from=(from+3)%4; } while (!active.contains(from));
        turn=from;
        draw(false);
    }
    private void draw(boolean tail) {
        if (wall.isEmpty()) { phase=EXHAUSTED; return; }
        hands.get(turn).add(tail?wall.removeLast():wall.removeFirst());
        passed[turn]=false;
        drawn=true;
        replacement=tail;
        phase=DISCARD;
    }
    public boolean canRespond(int seat,Round.Response action) {
        if (!active.contains(seat) || seat==turn || offeredTile().isEmpty()) return false;
        if (action==WIN) return discardWin(seat).isPresent();
        if (locked(seat) || phase!=RESPOND || wall.isEmpty() || (action!=PUNG && action!=OPEN_KONG)) return false;
        var tile=offeredTile().orElseThrow();
        return Suit.of(tile)!=missing.get(seat) && Collections.frequency(hands.get(seat),tile)>=(action==PUNG?2:3);
    }
    private int pung(Tile tile) {
        var row=groups.get(turn);
        for (int i=0;i<row.size();i++) if (row.get(i).kind()==Meld.Kind.PUNG && row.get(i).tiles().getFirst()==tile) return i;
        return -1;
    }
    public boolean canKong(int seat,Tile tile) {
        if (seat!=turn || locked(seat) || !hasDrawnTile() || wall.isEmpty() || !hands.get(turn).contains(tile) || Suit.of(tile)==missing.get(turn)) return false;
        return pung(tile)>=0 || Collections.frequency(hands.get(turn),tile)==4;
    }
    public boolean declareKong(int seat,Tile tile,int rev) {
        if (rev!=revision || !canKong(seat,tile)) return false;
        revision++;
        pending=pung(tile);
        if (pending>=0) phase=ROB_KONG;
        else {
            hands.get(turn).removeIf(t -> t==tile);
            kong(new Meld(Meld.Kind.CONCEALED_KONG,Collections.nCopies(4,tile),turn));
        }
        return true;
    }
    private void kong(Meld meld) {
        if (pending>=0) groups.get(turn).set(pending, meld);
        else groups.get(turn).add(meld);
        pending=-1;
        kongs.add(new Kong(revision,turn,meld,active()));
        draw(true);
    }
    public boolean resolve(Map<Integer,Round.Response> responses,int rev) {
        return resolve(responses,rev,Set.of());
    }
    public boolean resolve(Map<Integer,Round.Response> responses,int rev,Set<Integer> timeouts) {
        if (rev!=revision || offeredTile().isEmpty()) return false;
        var winners=new HashSet<Integer>();
        int claimant=-1;
        for (var entry:responses.entrySet()) {
            if (entry.getKey()==null || !canRespond(entry.getKey(),entry.getValue())) return false;
            if (entry.getValue()==WIN) winners.add(entry.getKey());
            else claimant=entry.getKey(); // Only one opponent can hold two of this face.
        }
        for (int s=0;s<4;s++) if (!winners.contains(s) && !timeouts.contains(s) && discardWin(s).isPresent()) passed[s]=true;
        var tile=offeredTile().orElseThrow();
        revision++;
        if (!winners.isEmpty()) {
            if (phase==ROB_KONG) {
                hands.get(turn).remove(tile);
                rivers.get(turn).add(tile);
                pending=-1;
            }
            recordWins(winners,tile,phase==ROB_KONG?Source.ROBBED:replacement?Source.AFTER_KONG:Source.DISCARD_WIN);
        } else if (phase==ROB_KONG) {
            hands.get(turn).remove(tile);
            kong(new Meld(Meld.Kind.ADDED_KONG,Collections.nCopies(4,tile),groups.get(turn).get(pending).fromSeat()));
        } else if (claimant<0) advance(turn);
        else {
            boolean quad=responses.get(claimant)==OPEN_KONG;
            int actor=turn;
            rivers.get(actor).removeLast();
            turn=claimant;
            for (int i=0;i<(quad?3:2);i++) hands.get(turn).remove(tile);
            if (quad) kong(new Meld(Meld.Kind.OPEN_KONG,Collections.nCopies(4,tile),actor));
            else {
                groups.get(turn).add(new Meld(Meld.Kind.PUNG,Collections.nCopies(3,tile),actor));
                phase=DISCARD;
                drawn=replacement=false;
            }
        }
        return true;
    }
    public List<Round.WaitCount> visibleWaits(int seat,Tile discard) {
        if (!active.contains(seat) || phase==WON || phase==EXHAUSTED || (phase==ROB_KONG && seat==turn)) return List.of();
        var row=new ArrayList<>(hands.get(seat));
        if (phase==DISCARD && seat==turn) {
            int index=locked(seat)?row.lastIndexOf(discard):row.indexOf(discard);
            if (!legalDiscard(seat,index)) return List.of();
            row.remove(index);
        } else if (discard!=null) return List.of();
        var waits=SichuanHand.waits(row,groups.get(seat),missing.get(seat));
        if (waits.isEmpty()) return List.of();
        var seen=new EnumMap<Tile,Integer>(Tile.class);
        java.util.function.Consumer<Tile> mark=t -> seen.merge(t,1,Integer::sum);
        hands.get(seat).forEach(mark);
        setAside().forEach(mark);
        for (int s=0;s<4;s++) {
            rivers.get(s).forEach(mark);
            for (var meld:groups.get(s)) if (s==seat || meld.kind()!=Meld.Kind.CONCEALED_KONG) meld.tiles().forEach(mark);
        }
        if (phase==ROB_KONG) mark.accept(offeredTile().orElseThrow());
        return waits.stream().map(t -> new Round.WaitCount(new MahjongRules.Wait(t,true,!passed[seat]),4-seen.getOrDefault(t,0))).toList();
    }
}
