package com.achuanrorb.acmahjong.core;

import java.util.List;

/** Server-side group. Added kongs retain the original pung supplier. */
public record Meld(Kind kind, List<Tile> tiles, int fromSeat) {
    public enum Kind { CHOW, PUNG, OPEN_KONG, CONCEALED_KONG, ADDED_KONG }

    public Meld { tiles = List.copyOf(tiles); }

    public boolean openKong() { return kind == Kind.OPEN_KONG || kind == Kind.ADDED_KONG; }
}
