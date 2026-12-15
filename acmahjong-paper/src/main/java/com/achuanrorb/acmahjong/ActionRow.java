package com.achuanrorb.acmahjong;

import java.util.*;

/** Rendering and picking share the same seat-local plane. */
final class ActionRow {
    private ActionRow() {}
    static final double Z=1.39, Y=1.405, HEIGHT=.16, INFO_Y=1.575;
    record Plane(double y,double z,double infoY) {}
    static final Plane PLAYING=new Plane(Y,Z,INFO_Y), LOBBY=new Plane(1.58,.32,1.80);
    static final Plane OPTIONS=new Plane(1.35,.32,2.02), QUICK=new Plane(1.82,Z,2.04);
    private static final double GAP=.048, MAX_WIDTH=2.24;
    static final double CENTRE_GAP=.34;
    static final float COMPACT_TILE=.30f;
    enum Kind {
        MODE(0x21547B), SELECTED(0x087452), START(0x985316), DANGER(0xA43146),
        WIN(0xBB283F), KONG(0x6941AB), PUNG(0x175FAD), CHOW(0x007263), PASS(0x414D60), PLAY(0x985316), NEXT(0x087452);
        final int rgb;
        Kind(int rgb) { this.rgb=rgb; }
    }
    record Key(String caption,Kind kind,int choice) {
        String text() { return "  "+caption+"  "; }
        int pixels() { return 17+textWidth(caption); }
        double naturalWidth() { return Math.max(.35,pixels()*.012); }
    }
    static int textWidth(String text) {
        return text.codePoints().map(c -> c==' '?4:c<128?6:9).sum();
    }
    record Button(Key key,double x,double width) {
        float scaleX() { return (float)(width/.025/key.pixels()); }
    }
    static List<Button> layout(List<Key> keys) {
        return group(keys,MAX_WIDTH,0,0);
    }
    // A fixed centre slot keeps the public discard clear even if a menu is already open.
    static List<Button> shortcuts(Plane plane,List<Key> keys) {
        if (plane!=QUICK || keys.isEmpty()) return layout(keys);
        if (keys.size()==1) return group(keys,.62,.91,0);
        int split=keys.size()/2;
        var row=new ArrayList<>(group(keys.subList(0,split),1.04,-CENTRE_GAP/2,-1));
        row.addAll(group(keys.subList(split,keys.size()),1.04,CENTRE_GAP/2,1));
        return List.copyOf(row);
    }
    private static List<Button> group(List<Key> keys,double limit,double anchor,int direction) {
        if (keys.isEmpty()) return List.of();
        double total=keys.stream().mapToDouble(Key::naturalWidth).sum();
        double gaps=(keys.size()-1)*GAP;
        double scale=Math.min(1,(limit-gaps)/total);
        double left=anchor-(total*scale+gaps)*(1-direction)/2;
        var row=new ArrayList<Button>();
        for (var k:keys) {
            double width=k.naturalWidth()*scale;
            row.add(new Button(k,left+width/2,width));
            left+=width+GAP;
        }
        return List.copyOf(row);
    }
    static int pick(List<Button> row,double x,double y,double z,double dx,double dy,double dz,int side) {
        return pick(PLAYING,row,x,y,z,dx,dy,dz,side);
    }
    static int pick(Plane plane,List<Button> row,double x,double y,double z,double dx,double dy,double dz,int side) {
        var eye=HandLayout.rotate(x,z,-side);
        var dir=HandLayout.rotate(dx,dz,-side);
        if (dir.z()>=-1e-6 || eye.z()<=plane.z()) return -1;
        double t=(plane.z()-eye.z())/dir.z();
        if (t>5 || Math.abs(y+t*dy-plane.y())>HEIGHT/2) return -1;
        double hit=eye.x()+t*dir.x();
        for (int i=0;i<row.size();i++) {
            var button=row.get(i);
            if (Math.abs(hit-button.x())<=button.width()/2) return i;
        }
        return -1;
    }
}
