package com.achuanrorb.acmahjong;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

final class CommandHints {
    private static final List<String> PLAYER = List.of("table", "seat", "deal", "menu", "river",
            "watch", "rejoin", "leave", "next", "score", "history", "resume", "dissolve", "play", "reset", "clear", "pickup");
    private static final List<String> DEV = List.of("token", "faces", "start");

    static boolean developer(boolean enabled, Predicate<String> allowed) {
        return enabled && allowed.test("acmahjong.dev");
    }

    static List<String> admin(Predicate<String> allowed) {
        return List.of("list", "info", "repair", "clear", "reload").stream().filter(a -> allowed.test("acmahjong.admin." + a)).toList();
    }

    static List<String> complete(boolean player, boolean dev, Predicate<String> allowed, String... args) {
        if (args.length == 0) return List.of();
        var options = new ArrayList<String>();
        if (args.length == 1) {
            options.add("help");
            if (player) {
                options.addAll(PLAYER);
                if (!allowed.test("acmahjong.table")) options.remove("table");
                if (allowed.test("acmahjong.kit")) options.add("kit");
                if (dev) options.add("dev");
            }
            if (!admin(allowed).isEmpty()) options.add("admin");
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "admin" -> options.addAll(admin(allowed));
                case "seat", "river" -> { if (player) options.addAll(List.of("1", "2", "3", "4")); }
                case "dev" -> { if (player && dev) options.addAll(DEV); }
            }
        } else if (args.length == 3 && player && dev && args[0].equalsIgnoreCase("dev") && args[1].equalsIgnoreCase("faces")) {
            options.addAll(List.of("1", "2", "3"));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}
