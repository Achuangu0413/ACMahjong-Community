package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.Map;
import java.util.HashMap;
import static com.achuanrorb.acmahjong.core.Meld.Kind;
import java.util.Optional;
import java.util.Set;
import static com.achuanrorb.acmahjong.core.HandEvaluator.*;

/** Server-only, serialized by the table owner. Revision identifies one pending action. */
public final class Round implements GameRound {
    public enum Phase { DISCARD, RESPOND, ROB_KONG, WON, EXHAUSTED }
    // LOW/MIDDLE/HIGH describe the claimed tile's position in the sequence.
    public enum Response { CHOW_LOW, CHOW_MIDDLE, CHOW_HIGH, PUNG, OPEN_KONG, WIN }
    public record Winner(int seat, Win win, Source source) {}

    private final int dealer;
    private final Tile gold;
    private final Wall wall;
    private final List<List<Tile>> hands = new ArrayList<>();
    private final List<List<Tile>> flowers = new ArrayList<>();
    private final List<List<Tile>> rivers = new ArrayList<>();
    private final List<List<Meld>> melds = new ArrayList<>();
    private int pendingPung = -1;
    private final Optional<OpeningWin> openingWin;
    private int turn;
    private int revision;
    private Phase phase = Phase.DISCARD;
    private Source drawSource;
    private Winner winner;

    private final MahjongRules rules;

    public Round(Opening opening) { this(opening,MahjongRules.standard()); }

    Round(Opening opening,MahjongRules rules) {
        this.rules=rules;
        gold = opening.gold();
        dealer = opening.dealer();
        turn = dealer;
        openingWin = FuzhouRules.INSTANCE.openingWin(opening);
        wall = new Wall(opening.wall());
        for (int seat = 0; seat < 4; seat++) {
            hands.add(new ArrayList<>(opening.hands().get(seat)));
            flowers.add(new ArrayList<>(opening.flowers().get(seat)));
            melds.add(new ArrayList<>());
            rivers.add(new ArrayList<>());
        }
        openingWin.ifPresent(result -> {
            hands.set(result.seat(), result.hand());
            winner = new Winner(result.seat(), result.win(), result.event() == OpeningWin.Event.CLAIM_GOLD
                    ? Source.CLAIM_GOLD : Source.DEALER_OPENING);
            phase = Phase.WON;
        });
    }

    public Phase phase() { return phase; }
    public int dealer() { return dealer; }
    public int turn() { return turn; }
    public int revision() { return revision; }
    public Tile gold() { return gold; }
    public List<Tile> hand(int seat) { return List.copyOf(hands.get(seat)); }
    public List<Tile> flowers(int seat) { return List.copyOf(flowers.get(seat)); }
    public List<Tile> river(int seat) { return List.copyOf(rivers.get(seat)); }
    public Optional<Winner> winner() { return Optional.ofNullable(winner); }
    public Optional<OpeningWin> openingWin() { return openingWin; }
    public int wallSize() { return openingWin.isPresent() ? openingWin.get().wall().size() : wall.size(); }
    public List<Tile> wall() { return openingWin.map(OpeningWin::wall).orElseGet(wall::snapshot); }
    public List<Meld> melds(int seat) { return List.copyOf(melds.get(seat)); }
    public record WaitCount(MahjongRules.Wait win, int maximum) {}

    /** Null discard requests the current waits between turns. Never inspect the wall or other hands. */
    public List<WaitCount> visibleWaits(int seat, Tile discard) {
        if (phase == Phase.WON || phase == Phase.EXHAUSTED || (phase == Phase.ROB_KONG && seat == turn))
            return List.of();
        var before = new ArrayList<>(hands.get(seat));
        if (phase == Phase.DISCARD && turn == seat) {
            if (discard == null || discard == gold || !before.remove(discard)) return List.of();
        } else if (discard != null) return List.of();
        var waits = FuzhouRules.INSTANCE.waits(before, melds.get(seat).size(), gold);
        if (waits.isEmpty()) return List.of();
        int[] left = new int[Tile.values().length];
        for (Tile t : rules.deck()) left[t.ordinal()]++;
        left[gold.ordinal()]--;
        // The proposed discard remains visible. Claimed tiles have already left the river.
        for (Tile t : hands.get(seat)) left[t.ordinal()]--;
        for (int s = 0; s < 4; s++) {
            for (Tile t : rivers.get(s)) left[t.ordinal()]--;
            for (Meld group : melds.get(s)) {
                if (s != seat && group.kind() == Kind.CONCEALED_KONG) continue;
                for (Tile t : group.tiles()) left[t.ordinal()]--;
            }
        }
        if (phase == Phase.ROB_KONG) left[offeredTile().orElseThrow().ordinal()]--;
        return waits.stream().map(w -> new WaitCount(w, left[w.tile().ordinal()])).toList();
    }

    public int reserve() {
        int open = 0, concealed = 0;
        for (var row : melds) for (var meld : row) {
            if (meld.openKong()) open++;
            if (meld.kind() == Kind.CONCEALED_KONG) concealed++;
        }
        return Wall.reserve(flowers, open, concealed);
    }
    public boolean lastDiscard() { return phase == Phase.RESPOND && !wall.canDraw(reserve()); }

    public boolean discard(int seat, int index, int expectedRevision) {
        if (phase != Phase.DISCARD || seat != turn || expectedRevision != revision) return false;
        var hand = hands.get(turn);
        if (index < 0 || index >= hand.size() || hand.get(index) == gold) return false;
        rivers.get(turn).add(hand.remove(index));
        phase = Phase.RESPOND;
        revision++;
        return true;
    }

    public Optional<Win> selfWin() {
        if (phase != Phase.DISCARD || drawSource == null) return Optional.empty();
        var hand = hands.get(turn);
        return FuzhouRules.INSTANCE.evaluate(hand.subList(0, hand.size() - 1), melds.get(turn).size(), hand.getLast(), gold, drawSource);
    }

    public boolean declareSelfWin(int seat, int expectedRevision) {
        if (seat != turn || expectedRevision != revision) return false;
        var win = selfWin();
        if (win.isEmpty()) return false;
        winner = new Winner(turn, win.get(), drawSource);
        phase = Phase.WON;
        revision++;
        return true;
    }

    public Optional<Tile> offeredTile() {
        return switch (phase) {
            case RESPOND -> Optional.of(rivers.get(turn).getLast());
            case ROB_KONG -> Optional.of(melds.get(turn).get(pendingPung).tiles().getFirst());
            default -> Optional.empty();
        };
    }

    public Optional<Win> discardWin(int seat) {
        if (seat == turn || seat < 0 || seat >= 4) return Optional.empty();
        return offeredTile().flatMap(tile -> FuzhouRules.INSTANCE.evaluate(hands.get(seat), melds.get(seat).size(),
                tile, gold, Source.DISCARD));
    }

    /** Tiles supplied from the responder's hand, excluding the offered tile. */
    static List<Tile> required(Response action, Tile tile) {
        if (action == Response.PUNG) return List.of(tile, tile);
        if (action == Response.OPEN_KONG) return List.of(tile, tile, tile);
        int rank = tile.ordinal();
        int start = switch (action) {
            case CHOW_LOW -> rank;
            case CHOW_MIDDLE -> rank - 1;
            case CHOW_HIGH -> rank - 2;
            default -> throw new IllegalArgumentException("not a meld");
        };
        int suit = rank / 9 * 9;
        if (start < suit || start > suit + 6) return List.of();
        var pair = new ArrayList<Tile>();
        for (int i = start; i <= start + 2; i++) if (i != rank) pair.add(Tile.values()[i]);
        return pair;
    }

    public boolean canRespond(int seat, Response action) {
        if (seat < 0 || seat >= 4 || seat == turn || action == null) return false;
        if (action == Response.WIN) return discardWin(seat).isPresent();
        if (phase != Phase.RESPOND || lastDiscard() || melds.get(seat).size() >= 5) return false;
        if (action == Response.OPEN_KONG && !wall.canDraw(reserve() + 1)) return false;
        if (action != Response.PUNG && action != Response.OPEN_KONG && seat != (turn + 3) % 4) return false;
        var needed = required(action, rivers.get(turn).getLast());
        if (needed.isEmpty() || needed.contains(gold)) return false;
        var available = new ArrayList<>(hands.get(seat));
        for (Tile tile : needed) if (!available.remove(tile)) return false;
        // A chow or pung must leave a legal discard; a kong draws first.
        return action == Response.OPEN_KONG || available.stream().anyMatch(t -> t != gold);
    }

    public boolean resolveWins(Set<Integer> claims, int expectedRevision) {
        var responses = new HashMap<Integer, Response>();
        for (int seat : claims) responses.put(seat, Response.WIN);
        return resolve(responses, expectedRevision);
    }

    /** One validated batch per event. Omitted seats pass; ties follow play order. */
    public boolean resolve(Map<Integer, Response> responses, int expectedRevision) {
        if ((phase != Phase.RESPOND && phase != Phase.ROB_KONG) || expectedRevision != revision) return false;
        for (var entry : responses.entrySet()) {
            if (entry.getKey() == null || !canRespond(entry.getKey(), entry.getValue())) return false;
        }
        int best = -1, priority = 0;
        for (int offset = 1; offset < 4; offset++) {
            int seat = Math.floorMod(turn - offset, 4);
            Response action = responses.get(seat);
            if (action == null) continue;
            int score = switch (action) {
                case WIN -> discardWin(seat).orElseThrow() == Win.GOLD_PAIR ? 4 : 3;
                case OPEN_KONG, PUNG -> 2;
                default -> 1;
            };
            if (score > priority) {
                best = seat;
                priority = score;
            }
        }
        revision++;
        if (best >= 0 && responses.get(best) == Response.WIN) {
            winner = new Winner(best, discardWin(best).orElseThrow(), Source.DISCARD);
            Tile tile = offeredTile().orElseThrow();
            if (phase == Phase.ROB_KONG) hands.get(turn).remove(tile);
            else rivers.get(turn).removeLast();
            hands.get(best).add(tile);
            phase = Phase.WON;
        } else if (phase == Phase.ROB_KONG) {
            var pung = melds.get(turn).get(pendingPung);
            Tile tile = pung.tiles().getFirst();
            hands.get(turn).remove(tile);
            melds.get(turn).set(pendingPung, new Meld(Kind.ADDED_KONG, Collections.nCopies(4, tile), pung.fromSeat()));
            draw(true);
        } else if (best >= 0) {
            takeDiscard(best, responses.get(best));
        } else {
            turn = (turn + 3) % 4;
            draw(false);
        }
        pendingPung = -1;
        return true;
    }

    private void takeDiscard(int seat, Response action) {
        Tile tile = rivers.get(turn).removeLast();
        var group = new ArrayList<>(required(action, tile));
        for (Tile owned : group) hands.get(seat).remove(owned);
        group.add(tile);
        Collections.sort(group);
        Kind kind = switch (action) {
            case PUNG -> Kind.PUNG;
            case OPEN_KONG -> Kind.OPEN_KONG;
            default -> Kind.CHOW;
        };
        melds.get(seat).add(new Meld(kind, group, turn));
        turn = seat;
        drawSource = null;
        phase = Phase.DISCARD;
        if (kind == Kind.OPEN_KONG) draw(true);
    }

    public boolean hasDrawnTile() { return phase == Phase.DISCARD && (drawSource != null || revision == 0); }

    public boolean canKong(int seat, Tile tile) {
        if (!hasDrawnTile() || seat != turn || tile == gold || !hands.get(turn).contains(tile)) return false;
        for (var group : melds.get(turn)) {
            if (group.kind() == Kind.PUNG && group.tiles().getFirst() == tile) return wall.canDraw(reserve() + 1);
        }
        return Collections.frequency(hands.get(turn), tile) == 4 && wall.canDraw(reserve() + 2);
    }

    /** A proposed upgrade leaves both pung and fourth tile untouched until all players pass. */
    public boolean declareKong(int seat, Tile tile, int expectedRevision) {
        if (revision != expectedRevision || !canKong(seat, tile)) return false;
        var groups = melds.get(turn);
        for (int i = 0; i < groups.size(); i++) {
            var group = groups.get(i);
            if (group.kind() == Kind.PUNG && group.tiles().getFirst() == tile) {
                pendingPung = i;
                phase = Phase.ROB_KONG;
                revision++;
                return true;
            }
        }
        hands.get(turn).removeIf(t -> t == tile);
        groups.add(new Meld(Kind.CONCEALED_KONG, Collections.nCopies(4, tile), turn));
        revision++;
        draw(true);
        return true;
    }

    private void draw(boolean replacement) {
        while (wall.canDraw(reserve())) {
            Tile tile = wall.draw(replacement, reserve());
            if (!tile.isFlower()) {
                hands.get(turn).add(tile);
                drawSource = replacement ? Source.REPLACEMENT : Source.DRAW;
                phase = Phase.DISCARD;
                return;
            }
            flowers.get(turn).add(tile);
            replacement = true;
        }
        phase = Phase.EXHAUSTED;
    }
}
