package com.achuanrorb.acmahjong;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Durable furniture only. Region writers serialize the entire read-modify-save. Readers get immutable snapshots. */
final class TableStore {
    record Site(UUID world,int x,int y,int z,int facing,UUID owner) {
        Site {
            Objects.requireNonNull(world);
            Objects.requireNonNull(owner);
            if (facing<0 || facing>3 || Math.abs((long)x)>30_000_000 || Math.abs((long)z)>30_000_000)
                throw new IllegalArgumentException("Invalid table coordinates or orientation");
        }

        boolean near(UUID other,double cx,double cy,double cz) {
            double dx=x+.5-cx, dy=y-cy, dz=z+.5-cz;
            return world.equals(other) && dx*dx+dy*dy+dz*dz<=64;
        }

        String encode() { return world+" "+x+" "+y+" "+z+" "+facing+" "+owner; }

        static Site parse(String line) {
            var a=line.split(" ");
            if (a.length!=6) throw new IllegalArgumentException("Invalid table record");
            return new Site(UUID.fromString(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]),
                    Integer.parseInt(a[3]),Integer.parseInt(a[4]),UUID.fromString(a[5]));
        }
    }

    private static final String HEADER="ACMahjong tables v1";
    private final Path file;
    private volatile List<Site> sites=List.of();

    TableStore(Path file) throws IOException {
        this.file=file;
        if (Files.notExists(file)) return;
        var lines=Files.readAllLines(file);
        if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) throw new IOException("Invalid table file: "+file);
        var loaded=new ArrayList<Site>();
        for (int i=1;i<lines.size();i++) {
            try {
                var site=Site.parse(lines.get(i));
                if (overlaps(loaded,site)) throw new IllegalArgumentException("Duplicate or overlapping table");
                loaded.add(site);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid table at "+file+":"+(i+1),e);
            }
        }
        sites=List.copyOf(loaded);
    }

    List<Site> sites() { return sites; }

    private static boolean overlaps(List<Site> all,Site s) {
        return all.stream().anyMatch(t -> t.near(s.world,s.x+.5,s.y,s.z+.5));
    }

    synchronized boolean add(Site site) throws IOException {
        if (overlaps(sites,site)) return false;
        var next=new ArrayList<>(sites);
        next.add(site);
        save(next);
        return true;
    }

    synchronized boolean remove(Site site,UUID actor) throws IOException {
        if (!site.owner.equals(actor)) return false;
        var next=new ArrayList<>(sites);
        if (!next.remove(site)) return false;
        save(next);
        return true;
    }

    private void save(List<Site> next) throws IOException {
        Files.createDirectories(file.getParent());
        var temp=Files.createTempFile(file.getParent(),"tables-",".tmp");
        try {
            var lines=new ArrayList<String>();
            lines.add(HEADER);
            next.forEach(site -> lines.add(site.encode()));
            Files.write(temp,lines);
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            sites=List.copyOf(next);
        } finally { Files.deleteIfExists(temp); }
    }
}
