package com.achuanrorb.acmahjong;

import java.util.*;
import static com.achuanrorb.acmahjong.ActionRow.Kind.*;

/** Private shortcuts use a separate row so they never replace a legal move. */
enum Shortcut {
    LESS("< 减局"), PLUS("加局 >"), RULES("玩法说明"), LEAVE("离座",PASS),
    MORE("更多"), CLOSE("收起",PASS), BACK("返回",PASS),
    ON("自动胡 关",PASS), OFF("自动胡 开",SELECTED), AUTO("开启托管"), RESUME("解除托管",SELECTED),
    WATCH("暂离",PASS), DATA("查看"), SCORE("积分"), HISTORY("战绩"), RIVER("牌河"),
    DISSOLVE("解散",DANGER), VOTE("解散投票"), AGREE("同意",SELECTED), REFUSE("拒绝",DANGER),
    CONFIRM("确认",DANGER), CANCEL("取消",PASS), RESULT("结算"), AGAIN("再来一场",SELECTED), LOBBY("返回候场"),
    PREV("上一页"), NEXT_PAGE("下一页");

    final ActionRow.Key key;
    Shortcut(String label) { this(label,MODE); }
    Shortcut(String label,ActionRow.Kind kind) { key=new ActionRow.Key(label,kind,-1); }

    static List<Shortcut> lobby(boolean owner) {
        return owner?List.of(LESS,PLUS,RULES,LEAVE):List.of(RULES,LEAVE);
    }
    static List<Shortcut> settings(boolean ended,boolean managed,boolean allowed,boolean enabled) {
        if (ended) return List.of(DATA,WATCH,CLOSE);
        if (managed) return List.of(RESUME,DATA,WATCH,CLOSE);
        return allowed?List.of(enabled?OFF:ON,AUTO,DATA,WATCH,CLOSE):List.of(AUTO,DATA,WATCH,CLOSE);
    }
    static List<String> pages(List<String> lines) {
        var rows=new ArrayList<String>();
        for (var line:lines) {
            int start=0;
            while (start<line.length()) {
                int end=start,space=-1,width=0;
                while (end<line.length()) {
                    int c=line.codePointAt(end);
                    width+=c==' '?4:c<128?6:9;
                    if (width>207) break;
                    if (c==' ') space=end;
                    end+=Character.charCount(c);
                }
                if (end<line.length() && space>start+8) end=space;
                rows.add(line.substring(start,end).strip());
                start=end;
                while (start<line.length() && line.charAt(start)==' ') start++;
            }
        }
        var pages=new ArrayList<String>();
        for (int i=0;i<rows.size();i+=4) pages.add(String.join("\n",rows.subList(i,Math.min(i+4,rows.size()))));
        return pages.isEmpty()?List.of("暂无记录"):List.copyOf(pages);
    }
}
