package com.achuanrorb.acmahjong.core;

import java.util.*;
import static com.achuanrorb.acmahjong.core.Round.Phase.*;
import static com.achuanrorb.acmahjong.core.Round.Response.*;
import static com.achuanrorb.acmahjong.core.GuangzhouHand.Pattern;
import static com.achuanrorb.acmahjong.core.GuangzhouScore.Source;

/** No flowers, no gold, no reserved tail. The winning discard stays at its source for multi-win. */
final class GuangzhouRound implements GameRound {
    private final int dealer;
    private final List<List<Tile>> hands = new ArrayList<>(), rivers = new ArrayList<>();
    private final List<List<Meld>> groups = new ArrayList<>();
    private final Deque<Tile> wall;
    private Round.Phase phase = DISCARD;
    private int turn, revision, pending = -1;
    private Source draw = Source.DRAW;
    private GuangzhouScore result;

    GuangzhouRound(ThirteenTileDeal deal) {
        turn = dealer = deal.dealer();
        wall = new ArrayDeque<>(deal.wall());
        for (var hand : deal.hands()) {
            hands.add(new ArrayList<>(hand));
            rivers.add(new ArrayList<>());
            groups.add(new ArrayList<>());
        }
    }
    public int dealer() { return dealer; }
    public boolean hasDrawnTile() { return phase == DISCARD && draw != null; }
    public Optional<Tile> offeredTile() {
        return phase == ROB_KONG || phase == RESPOND ? Optional.of(offered()) : Optional.empty();
    }
    public Optional<Pattern> discardWin(int seat) {
        return seat >= 0 && seat < 4 && seat != turn && offeredTile().isPresent() ? claim(seat) : Optional.empty();
    }
    public List<Round.WaitCount> visibleWaits(int seat, Tile discard) {
        return waitCounts(seat,discard).entrySet().stream().map(e -> new Round.WaitCount(
                new MahjongRules.Wait(e.getKey(),true,true),e.getValue())).toList();
    }
    public int turn() { return turn; }
    public int revision() { return revision; }
    public Round.Phase phase() { return phase; }
    public List<Tile> hand(int s) { return List.copyOf(hands.get(s)); }
    public List<Tile> river(int s) { return List.copyOf(rivers.get(s)); }
    public List<Meld> melds(int s) { return List.copyOf(groups.get(s)); }
    public int wallSize() { return wall.size(); }
    public List<Tile> wall() { return List.copyOf(wall); }
    Optional<GuangzhouScore> result() { return Optional.ofNullable(result); }

    public boolean discard(int seat, int index, int rev) {
        if (phase != DISCARD || seat != turn || rev != revision || index < 0 || index >= hands.get(seat).size()) return false;
        rivers.get(turn).add(hands.get(turn).remove(index));
        revision++;
        phase = RESPOND;
        return true;
    }
    public Optional<Pattern> selfWin() {
        if (phase != DISCARD || draw == null) return Optional.empty();
        return GuangzhouHand.best(hands.get(turn), groups.get(turn)).map(p -> revision == 0 ? Pattern.HEAVEN : p);
    }
    public boolean declareSelfWin(int seat, int rev) {
        if (seat != turn || revision != rev) return false;
        var win = selfWin();
        if (win.isEmpty()) return false;
        revision++;
        finish(draw, Map.of(seat, win.get()));
        return true;
    }
    private void finish(Source source, Map<Integer,Pattern> wins) {
        result = GuangzhouScore.settle(dealer, turn, source, wins, groups);
        phase = wins.isEmpty() ? EXHAUSTED : WON;
    }
    private void draw(boolean tail) {
        if (wall.isEmpty()) { finish(Source.EXHAUSTED, Map.of()); return; }
        hands.get(turn).add(tail ? wall.removeLast() : wall.removeFirst());
        draw = tail ? Source.REPLACEMENT : Source.DRAW;
        phase = DISCARD;
    }
    private Tile offered() {
        return phase == ROB_KONG ? groups.get(turn).get(pending).tiles().getFirst() : rivers.get(turn).getLast();
    }
    private Optional<Pattern> claim(int seat) {
        var row = new ArrayList<>(hands.get(seat));
        row.add(offered());
        return GuangzhouHand.best(row,groups.get(seat)).map(p -> revision == 1 && phase == RESPOND ? Pattern.EARTH : p);
    }
    public boolean canRespond(int seat, Round.Response action) {
        if (seat < 0 || seat >= 4 || seat == turn || action == null || (phase != RESPOND && phase != ROB_KONG)) return false;
        if (action == WIN) return claim(seat).isPresent();
        if (phase == ROB_KONG || wall.isEmpty() || groups.get(seat).size() >= 4) return false;
        boolean chow = action != PUNG && action != OPEN_KONG;
        if (chow && (seat != (turn+3)%4 || offered().ordinal() >= Tile.EAST.ordinal())) return false;
        var needed = Round.required(action, offered());
        var available = new ArrayList<>(hands.get(seat));
        for (var tile : needed) if (!available.remove(tile)) return false;
        return !needed.isEmpty();
    }
    public boolean canKong(int seat, Tile tile) {
        if (!hasDrawnTile() || seat != turn || wall.isEmpty() || !hands.get(turn).contains(tile)) return false;
        return Collections.frequency(hands.get(turn),tile) == 4 || groups.get(turn).stream()
                .anyMatch(m -> m.kind() == Meld.Kind.PUNG && m.tiles().getFirst() == tile);
    }
    public boolean declareKong(int seat, Tile tile, int rev) {
        if (phase != DISCARD || draw == null || seat != turn || rev != revision || wall.isEmpty()
                || !hands.get(seat).contains(tile)) return false;
        var row = groups.get(turn);
        for (int i = 0; i < row.size(); i++) {
            var group = row.get(i);
            if (group.kind() == Meld.Kind.PUNG && group.tiles().getFirst() == tile) {
                pending = i;
                phase = ROB_KONG;
                revision++;
                return true;
            }
        }
        if (Collections.frequency(hands.get(turn),tile) != 4) return false;
        hands.get(turn).removeIf(t -> t == tile);
        row.add(new Meld(Meld.Kind.CONCEALED_KONG, Collections.nCopies(4,tile),turn));
        revision++;
        draw(true);
        return true;
    }
    public boolean resolve(Map<Integer,Round.Response> responses, int rev) {
        if ((phase != RESPOND && phase != ROB_KONG) || revision != rev) return false;
        var wins = new TreeMap<Integer,Pattern>();
        for (var entry : responses.entrySet()) {
            var seat = entry.getKey();
            if (seat == null || !canRespond(seat,entry.getValue())) return false;
            if (entry.getValue() == WIN) wins.put(seat,claim(seat).orElseThrow());
        }
        Tile tile = offered();
        revision++;
        if (!wins.isEmpty()) {
            if (phase == ROB_KONG) {
                hands.get(turn).remove(tile);
                rivers.get(turn).add(tile);
            }
            finish(phase == ROB_KONG ? Source.ROB_KONG : Source.DISCARD, wins);
        } else if (phase == ROB_KONG) {
            var pung = groups.get(turn).get(pending);
            hands.get(turn).remove(tile);
            groups.get(turn).set(pending,new Meld(Meld.Kind.ADDED_KONG,Collections.nCopies(4,tile),pung.fromSeat()));
            pending = -1;
            draw(true);
        } else if (responses.isEmpty()) {
            turn = (turn+3)%4;
            draw(false);
        } else {
            int seat = (turn+3)%4;
            for (var entry : responses.entrySet()) if (entry.getValue() == PUNG || entry.getValue() == OPEN_KONG) seat = entry.getKey();
            var action = responses.get(seat);
            var tiles = new ArrayList<>(Round.required(action,tile));
            for (var owned : tiles) hands.get(seat).remove(owned);
            tiles.add(rivers.get(turn).removeLast());
            tiles.sort(null);
            var kind = action == PUNG ? Meld.Kind.PUNG : action == OPEN_KONG ? Meld.Kind.OPEN_KONG : Meld.Kind.CHOW;
            groups.get(seat).add(new Meld(kind,tiles,turn));
            turn = seat;
            phase = DISCARD;
            draw = null;
            if (action == OPEN_KONG) draw(true);
        }
        return true;
    }

    Map<Tile,Integer> waitCounts(int seat, Tile discard) {
        if (result != null || (phase == ROB_KONG && seat == turn)) return Map.of();
        var before = new ArrayList<>(hands.get(seat));
        if (phase == DISCARD && seat == turn) {
            if (discard == null || !before.remove(discard)) return Map.of();
        } else if (discard != null) return Map.of();
        var waits = new EnumMap<Tile,Integer>(Tile.class);
        for (var t : GuangzhouHand.waits(before,groups.get(seat))) waits.put(t,4);
        if (waits.isEmpty()) return Map.of();
        java.util.function.Consumer<Tile> seen = t -> waits.computeIfPresent(t,(k,n) -> n-1);
        hands.get(seat).forEach(seen);
        for (int s = 0; s < 4; s++) {
            rivers.get(s).forEach(seen);
            for (var g : groups.get(s)) if (s == seat || g.kind() != Meld.Kind.CONCEALED_KONG) g.tiles().forEach(seen);
        }
        if (phase == ROB_KONG) seen.accept(offered());
        return Collections.unmodifiableMap(waits);
    }
}
