package com.achuanrorb.acmahjong;

/** Coordinates in blocks, relative to the centre of the table at floor height. */
final class HandLayout {
    static final int COUNT = 17;
    static final double ROW = 1.82, HEIGHT = 1.13, LIFT = .09;
    static double offset(int index) {
        return (index - 8) * .19 + (index == 16 ? .09 : -.09);
    }

    // In ItemDisplay NONE, model south (+Z) renders opposite the entity yaw.
    // Both the seat backrest and the marked face are model south, away from centre.
    static float displayYaw(int side) {
        return 90f * Math.floorMod(side + 2, 4);
    }

    record Point(double x, double z) {}
    static Point rotate(double x, double z, int side) {
        return switch (Math.floorMod(side, 4)) {
            case 0 -> new Point(x,z);
            case 1 -> new Point(-z,x);
            case 2 -> new Point(-x,-z);
            default -> new Point(z,-x);
        };
    }

    // Intersect the entire tile, including its top. Keep the unraised base clickable.
    static int pick(double x, double y, double z, double dx, double dy, double dz, int side, int raised) {
        return pickRaised(x,y,z,dx,dy,dz,side,raised<0?0:1<<raised);
    }

    static int pickRaised(double x,double y,double z,double dx,double dy,double dz,int side,int mask) {
        Point eye = rotate(x,z,-side), dir = rotate(dx,dz,-side);
        double nearest = 5;
        int hit = -1;
        for (int i=0; i<COUNT; i++) {
            double[] origin = {eye.x-offset(i), y-HEIGHT, eye.z-ROW};
            double[] direction = {dir.x,dy,dir.z};
            double[] half = {.0875,.125,.0625};
            double near = 0, far = nearest;
            for (int axis=0; axis<3; axis++) {
                double lo = -half[axis]-origin[axis];
                double hi = half[axis]-origin[axis]+(axis==1 && (mask & (1<<i))!=0 ? LIFT : 0);
                double v = direction[axis];
                if (Math.abs(v)<1e-9) {
                    if (lo>0 || hi<0) { far=-1; break; }
                } else {
                    near = Math.max(near,Math.min(lo/v,hi/v));
                    far = Math.min(far,Math.max(lo/v,hi/v));
                }
            }
            if (near<=far) { hit=i; nearest=near; }
        }
        return hit;
    }
}

