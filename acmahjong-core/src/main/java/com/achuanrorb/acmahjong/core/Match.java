package com.achuanrorb.acmahjong.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/** One table's serialized match. Only the currently owned round can post a score. */
public final class Match {
    public static final int DEFAULT_ROUNDS = 8;
    private final List<Settlement> history = new ArrayList<>();
    private final int[] totals = new int[4];
    private final int rounds;
    private final MahjongRules rules;
    private int dealer;
    private int streak;
    private GameRound active;
    private SichuanOpening preparation;

    public SichuanOpening prepare(long seed) {
        if (!(rules instanceof SichuanMode sc) || finished() || active!=null || preparation!=null)
            throw new IllegalStateException("cannot prepare a round");
        preparation=SichuanOpening.start(sc.mode,dealer,seed);
        return preparation;
    }

    public GameRound begin(SichuanOpening opening) {
        if (opening==null || opening!=preparation || finished()) throw new IllegalStateException("stale or foreign opening");
        active=new SichuanRound(opening.ready());
        preparation=null;
        return active;
    }
    private boolean dissolved;

    public Match() { this(ThreadLocalRandom.current().nextInt(4)); }

    /** Explicit initial dealer for replay. */
    public Match(int dealer) { this(dealer,DEFAULT_ROUNDS); }

    public static Match randomDealer(int rounds) { return new Match(ThreadLocalRandom.current().nextInt(4),rounds); }

    public Match(int dealer,int rounds) { this(dealer,rounds,MahjongRules.standard()); }

    public static Match randomDealer(int rounds,MahjongRules rules) {
        return new Match(ThreadLocalRandom.current().nextInt(4),rounds,rules);
    }

    public MahjongRules rules() { return rules; }

    public Match(int dealer,int rounds,MahjongRules rules) {
        this.rules=java.util.Objects.requireNonNull(rules);
        if (rounds<1 || rounds>32) throw new IllegalArgumentException("rounds");
        this.rounds=rounds;
        if (dealer < 0 || dealer >= 4) throw new IllegalArgumentException("dealer");
        this.dealer = dealer;
    }

    public int rounds() { return rounds; }
    public int dealer() { return dealer; }
    public int streak() { return streak; }
    public boolean finished() { return dissolved || history.size() == rounds; }
    public Optional<GameRound> active() { return Optional.ofNullable(active); }
    public List<Settlement> history() { return List.copyOf(history); }
    public List<Integer> totals() { return List.of(totals[0], totals[1], totals[2], totals[3]); }

    public GameRound start(List<Tile> order) {
        return start(order, seat -> {});
    }

    public GameRound start(List<Tile> order, java.util.function.IntConsumer flowerOwner) {
        if (finished() || active != null || preparation!=null) throw new IllegalStateException("cannot start another round");
        active = rules.start(dealer,order,flowerOwner);
        return active;
    }

    public Settlement settle(GameRound round) {
        if (active == null || active != round) throw new IllegalStateException("stale or foreign round");
        var result = rules.settle(round,streak);
        var deltas = result.deltas();
        for (int seat = 0; seat < 4; seat++) totals[seat] += deltas.get(seat);
        history.add(result);
        var next=rules.nextDealer(result);
        dealer=next.seat();
        streak=next.streak();
        active = null;
        return result;
    }

    /** Table code must first obtain unanimous consent. A completed round still counts. */
    public void dissolve() {
        if (active != null && (active.phase() == Round.Phase.WON || active.phase() == Round.Phase.EXHAUSTED))
            settle(active);
        active = null;
        preparation=null;
        dissolved = true;
    }
}
