package com.achuanrorb.acmahjong;

import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.entity.TextDisplay;
import org.joml.Matrix4f;

/** Shared styling for private text displays. Changes only on focus or content transitions. */
final class TableStyle {
    private TableStyle() {}
    static final Color PANEL=Color.fromARGB(0xF4102232), URGENT=Color.fromARGB(0xFA772535);
    static final TextColor GOLD=TextColor.color(0xFFDA87), LIGHT=TextColor.color(0xE7F2FA);
    private static final Pattern POINTS=Pattern.compile("(?<!\\S)([+-]\\d+|0)(?= / | 分|$)");

    static Matrix4f transform(float sx,float sy) {
        return new Matrix4f().translation(0,-.125f*sy,0).scale(sx,sy,1);
    }

    static void button(TextDisplay display,ActionRow.Button b,boolean active,boolean animate) {
        var key=b.key();
        display.setShadowed(!active);
        display.setBackgroundColor(Color.fromARGB(active?0xFFFFD16C:0xFA000000|key.kind().rgb));
        display.text(Component.text(key.text(),active?NamedTextColor.BLACK:NamedTextColor.WHITE));
        if (animate) {
            display.setInterpolationDuration(2);
            display.setInterpolationDelay(0);
            // Keep width and hit bounds fixed even in a dense multi-chow row.
            display.setTransformationMatrix(transform(b.scaleX(),active?.64f:.60f));
        }
    }

    static Component card(String title,String page,boolean scores,boolean urgent) {
        var result=Component.text("  "+title+"  ",urgent?NamedTextColor.WHITE:GOLD);
        int index=0;
        for (String line:page.split("\n")) {
            var color=index++%2==0?LIGHT:NamedTextColor.AQUA;
            result=result.append(Component.text("\n  "));
            int from=0;
            if (scores) {
                var matcher=POINTS.matcher(line);
                while (matcher.find()) {
                    var points=matcher.group();
                    result=result.append(Component.text(line.substring(from,matcher.start()),color))
                            .append(Component.text(points,points.equals("0")?NamedTextColor.GRAY:
                                    points.startsWith("+")?NamedTextColor.GREEN:NamedTextColor.RED));
                    from=matcher.end();
                }
            }
            result=result.append(Component.text(line.substring(from)+"  ",color));
        }
        return result;
    }
}
