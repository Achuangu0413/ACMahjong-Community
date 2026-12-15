package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.MahjongRules;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

/** Chat shortcuts always go through the existing permission and session checks. */
final class ChatGuide {
    private ChatGuide() {}

    static Component hint(String message) { return text(message,TableStyle.LIGHT); }
    static Component warning(String message) { return text("提示  ",YELLOW).append(hint(message)); }
    static Component button(String label,String command,String tip) {
        return action(label,command,tip,AQUA,false);
    }
    private static Component action(String label,String command,String tip,NamedTextColor color,boolean suggest) {
        String full="/acmahjong "+command;
        return text("["+label+"]",color).hoverEvent(text(tip,TableStyle.LIGHT))
                .clickEvent(suggest?ClickEvent.suggestCommand(full):ClickEvent.runCommand(full));
    }
    static Component start(String token) {
        return action("开始游戏","deal "+token,"按当前玩法开局，机器人补齐空座",GREEN,false);
    }
    static String shortName(MahjongRules mode) {
        String title=mode.title();
        return title.substring(title.lastIndexOf('·')+1);
    }
    static Component rejoin() { return button("回到原座","rejoin","靠近原桌后点击回座"); }
    static Component seat(int number,int count,boolean owner,String host,String token) {
        Component line=text(number+" 号座",GREEN).append(text(owner?"  ·  你是桌主":"  ·  桌主 "+host,TableStyle.GOLD))
                .append(text("  ·  已入座 "+count+"/4",GRAY));
        if (!owner) return line.append(hint("\n等待桌主开局  ")).append(button("查看牌桌","menu","查看玩法和座位"));
        return line.append(hint(count==1?"\n可单人开局，机器人补齐空座。":"\n空座由机器人补齐。"))
                .append(text("\n按 T 点击  ",GRAY)).append(button("选择玩法","menu","也可左键点击桌面按钮"))
                .append(text("  ")).append(start(token));
    }

    static void help(CommandSender sender,boolean developer,boolean seated,boolean reserved,boolean inGame) {
        var admin=CommandHints.admin(sender::hasPermission);
        if (!(sender instanceof Player)) {
            sender.sendMessage(admin.isEmpty()?"ACMahjong · 无可用管理指令":"牌桌管理 · /acmahjong admin "+String.join(" | ",admin));
            return;
        }
        Component card=text("◆ 方块雀馆",TableStyle.GOLD).append(text("  /  按 T 点击按钮",GRAY));
        if (seated) {
            card=card.append(Component.newline()).append(button(inGame?"对局菜单":"候场菜单","menu","右键桌面也可打开"));
            if (inGame) card=card.append(text("  ")).append(button("暂离保座","watch","暂时离座，由机器人代打"));
            else card=card.append(text("  Shift 离座",GRAY));
        } else if (reserved) {
            card=card.append(Component.newline()).append(rejoin()).append(text("  "))
                    .append(action("放弃座位","leave","本场无法再回座，按回车确认",RED,true));
        } else {
            card=card.append(hint("\n空手右键空椅，正式桌首位入座者为桌主。"));
            if (sender.hasPermission("acmahjong.table")) card=card.append(Component.newline())
                    .append(button("临时建桌","table","在脚下建临时桌并自动入座"));
            if (sender.hasPermission("acmahjong.kit")) card=card.append(sender.hasPermission("acmahjong.table")?text("  "):Component.newline()).append(button("领取桌椅","kit","领取正式桌套件，右键平地放置"));
        }
        if (!inGame && !reserved) {
            var modes=MahjongRules.available();
            for (int i=0;i<modes.size();i++) {
                String separator=i%2==1?"  /  ":i==0?"\n玩法  ":"\n        ";
                card=card.append(text(separator,GRAY)).append(text(shortName(modes.get(i)),TableStyle.GOLD));
            }
            card=card.append(hint("\n桌主可单人开局，机器人补齐空座。"));
        }
        card=card.append(text("\n左键",AQUA)).append(hint(" 选牌或点桌面按钮  ")).append(text("F",AQUA)).append(hint(" 出牌"));
        if (!admin.isEmpty()) {
            card=card.append(text("\n管理",TableStyle.GOLD));
            for (String cmd:admin) {
                String label=switch(cmd) {
                    case "list" -> "列表";
                    case "info" -> "详情";
                    case "repair" -> "修复";
                    case "clear" -> "清桌";
                    case "reload" -> "重载";
                    default -> cmd;
                };
                boolean target=!cmd.equals("list") && !cmd.equals("reload");
                card=card.append(text(" ")).append(action(label,"admin "+cmd+(target?" ":""),
                        target?"填写桌号后按回车确认":cmd.equals("reload")?"按回车确认重载配置":"查看活动桌和休眠桌",
                        cmd.equals("clear")?RED:AQUA,!cmd.equals("list")));
            }
        }
        if (developer) card=card.append(text("\n开发  /acmahjong dev token | faces | start",GRAY));
        sender.sendMessage(card);
    }
}
