package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.Tile;
import java.util.*;

/** Bridge from rule faces to CraftEngine ids. The anonymous back has no Tile. */
final class TileModels {
    private static final List<Tile> FACES = List.of(Tile.values());
    private static final Map<String,String> LABELS = new LinkedHashMap<>();
    static {
        for (Tile tile : FACES) {
            int n = tile.ordinal();
            String label = n < 27 ? "一二三四五六七八九".substring(n%9,n%9+1) + "万筒条".charAt(n/9)
                    : List.of("东风","南风","西风","北风","红中","发财","白板","春","夏","秋","冬","梅","兰","竹","菊").get(n-27);
            if (LABELS.put(id(tile),label)!=null) throw new IllegalStateException("Duplicate tile id: "+tile);
        }
    }

    static String id(Tile tile) {
        return tile.name().toLowerCase(Locale.ROOT).replace("tong","dot").replace("tiao","bamboo");
    }

    static String label(String id) { return Objects.requireNonNull(LABELS.get(id),id); }
    static Set<String> ids() { return Collections.unmodifiableSet(LABELS.keySet()); }

    // Nine suited tiles, then seasons/plants or the seven honors and a spring marker.
    static String sample(int page,int index) {
        if (index<9) return id(FACES.get((page-1)*9+index));
        return id(FACES.get((page==2 ? 27 : 34)+index-9));
    }
}
