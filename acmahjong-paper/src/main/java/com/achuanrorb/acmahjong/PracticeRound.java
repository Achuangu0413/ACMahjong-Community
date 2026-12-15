package com.achuanrorb.acmahjong;

import java.util.*;

/** Deterministic interaction fixture, not a legal Fuzhou wall or scoring engine. */
final class PracticeRound implements TableRound {
    static final int LIMIT=24;
    static final List<String> TILES=List.of("wan1","dot5","bamboo2");
    public int sortKey(String id) { return TILES.indexOf(id); }
    private final Map<Integer,List<String>> rows=new HashMap<>();
    private final int[] counts=new int[4];
    private int turn, revision;

    PracticeRound(Collection<Integer> seats,int first) {
        for (int side:seats) {
            if (side<0 || side>=4 || rows.containsKey(side)) throw new IllegalArgumentException("seat");
            List<String> row=new ArrayList<>();
            for (int i=0;i<16;i++) row.add(TILES.get((i+side)%3));
            sort(row);
            rows.put(side,row);
        }
        if (!rows.containsKey(first)) throw new IllegalArgumentException("first");
        turn=first;
        draw();
    }

    private void sort(List<String> row) { row.sort(Comparator.comparingInt(TILES::indexOf)); }
    private void draw() { rows.get(turn).add(TILES.get((turn+revision/rows.size()+1)%3)); }
    public int turn() { return turn; }
    public int revision() { return revision; }
    public List<String> hand(int side) { return List.copyOf(rows.getOrDefault(side,List.of())); }

    public Discard play(int side,int index,int expectedRevision) {
        if (turn<0 || turn!=side || expectedRevision!=revision || index<0 || index>=17) return null;
        var row=rows.get(side);
        String tile=row.remove(index);
        sort(row);
        var result=new Discard(side,counts[side]++,tile);
        revision++;
        // Finish after an equal number of turns, without drawing an extra tile.
        if (revision==LIMIT*rows.size()) turn=-1;
        else {
            do { turn=(turn+3)%4; } while (!rows.containsKey(turn));
            draw();
        }
        return result;
    }
}
