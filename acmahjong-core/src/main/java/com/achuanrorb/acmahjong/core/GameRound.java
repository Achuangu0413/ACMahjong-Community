package com.achuanrorb.acmahjong.core;

import java.util.*;

/** Operations shared by four-seat games. A null gold means the mode has no exposed wildcard. */
public interface GameRound {
    int dealer();
    int turn();
    int revision();
    Round.Phase phase();
    List<Tile> hand(int seat);
    List<Tile> river(int seat);
    List<Meld> melds(int seat);
    List<Tile> wall();
    default int wallSize() { return wall().size(); }
    default Tile gold() { return null; }
    default int reserve() { return 0; }
    default List<Tile> flowers(int seat) { return List.of(); }
    default Optional<OpeningWin> openingWin() { return Optional.empty(); }
    default Optional<Round.Winner> winner() { return Optional.empty(); }
    List<Round.WaitCount> visibleWaits(int seat, Tile discard);
    boolean discard(int seat, int index, int revision);
    boolean hasDrawnTile();
    Optional<?> selfWin();
    boolean declareSelfWin(int seat, int revision);
    Optional<Tile> offeredTile();
    Optional<?> discardWin(int seat);
    boolean canRespond(int seat, Round.Response action);
    boolean canKong(int seat, Tile tile);
    boolean declareKong(int seat, Tile tile, int revision);
    boolean resolve(Map<Integer, Round.Response> responses, int revision);
    default boolean resolveWins(Set<Integer> seats, int revision) {
        var responses = new HashMap<Integer,Round.Response>();
        for (int seat : seats) responses.put(seat, Round.Response.WIN);
        return resolve(responses,revision);
    }
}
