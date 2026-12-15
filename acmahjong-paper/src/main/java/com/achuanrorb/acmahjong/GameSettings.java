package com.achuanrorb.acmahjong;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.InvalidConfigurationException;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable per-match snapshot. Validate both documents before publishing either one. */
record GameSettings(int rounds,int discard,int response,boolean sounds,boolean animations,boolean autoWin,Map<String,String> messages) {
    GameSettings { messages=Map.copyOf(messages); }
    private static final Pattern SLOT=Pattern.compile("\\{[^{}]*}");
    private static List<String> slots(String text) {
        return SLOT.matcher(text).results().map(m -> m.group()).sorted().toList();
    }

    private static int number(YamlConfiguration yaml,String key,int min,int max) {
        int n=yaml.getInt(key);
        if (!yaml.isInt(key) || n<min || n>max) throw new IllegalArgumentException(key+": "+min+".."+max);
        return n;
    }

    static GameSettings read(Reader config,Reader messages,GameSettings defaults) throws IOException,InvalidConfigurationException {
        var y=new YamlConfiguration();
        var m=new YamlConfiguration();
        y.load(config);
        m.load(messages);
        var keys=new HashSet<>(y.getKeys(false));
        boolean hasAutoWin=keys.remove("auto-win");
        if (!keys.equals(Set.of("rounds","discard-seconds","response-seconds","sounds","animations")))
            throw new IllegalArgumentException("config.yml: missing or unknown keys");
        if (!y.isBoolean("sounds") || !y.isBoolean("animations")) throw new IllegalArgumentException("sounds/animations: true or false");
        if ((hasAutoWin || defaults==null) && !y.isBoolean("auto-win"))
            throw new IllegalArgumentException("config.yml: auto-win must be true or false");
        // Only new keys may be omitted when loading pre-0.2.23 files.
        var text=new HashMap<String,String>();
        if (defaults!=null) {
            var required=new HashSet<>(defaults.messages.keySet());
            required.removeAll(Set.of("win-on-label","win-off-label","win-enable-tip","win-disable-tip",
                    "win-enabled","win-disabled","win-submitted","table-created"));
            if (!m.getKeys(false).containsAll(required) || !defaults.messages.keySet().containsAll(m.getKeys(false)))
                throw new IllegalArgumentException("messages.yml: missing or unknown keys");
            text.putAll(defaults.messages);
        }
        for (String key:m.getKeys(false)) {
            String value=m.getString(key);
            if (!m.isString(key) || value==null || value.isBlank() || value.length()>512
                    || defaults!=null && !slots(value).equals(slots(defaults.messages.get(key))))
                throw new IllegalArgumentException("messages.yml: "+key);
            text.put(key,value);
        }
        return new GameSettings(number(y,"rounds",1,32),number(y,"discard-seconds",5,120),
                number(y,"response-seconds",3,60),y.getBoolean("sounds"),y.getBoolean("animations"),
                hasAutoWin?y.getBoolean("auto-win"):defaults.autoWin(),text);
    }

    GameSettings withRounds(int count) {
        if (count<1 || count>32) throw new IllegalArgumentException("rounds");
        return new GameSettings(count,discard,response,sounds,animations,autoWin,messages);
    }

    String text(String key) {
        return messages.get(key).replace("{rounds}",String.valueOf(rounds))
                .replace("{discard}",String.valueOf(discard)).replace("{response}",String.valueOf(response));
    }
}
