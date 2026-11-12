package io.github.miguellopesdel.rangi.client;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded local finger fits, independent of an entity's position or the hand's orientation. */
final class FistShape {
    private static final int LIMIT = 256;
    private static final double GRID = 1024;
    private static final double[] PARTS = {.42, .33, .25};
    private static final double[] LENGTHS = {.9, 1, .94, .74};
    private static final double MOST = Math.toRadians(100);
    private static final Map<Key, FistShape> CACHE = new LinkedHashMap<>(32, .75f, true);
    private record Key(long halfU, long halfV, long tall) { }

    final double halfU, halfV, thick, spacing, finger, palmLength, palmHalf;
    final double[][] u = new double[5][FistGrip.POINTS], v = new double[5][FistGrip.POINTS];
    final double[] height = new double[5];

    static FistShape get(double halfU, double halfV, double tall) {
        // Round outwards by less than a millimetre so cached fingers never enter the measured body.
        Key key = new Key((long)Math.ceil(Math.max(.06, halfU)*GRID),
                (long)Math.ceil(Math.max(.06, halfV)*GRID), Double.doubleToLongBits(tall));
        FistShape fit = CACHE.get(key);
        if (fit == null) {
            fit = new FistShape(key.halfU/GRID, key.halfV/GRID, tall);
            if (CACHE.size() >= LIMIT) CACHE.remove(CACHE.keySet().iterator().next());
            CACHE.put(key, fit);
        }
        return fit;
    }

    private FistShape(double halfU, double halfV, double tall) {
        this.halfU=halfU;this.halfV=halfV;
        thick=Math.max(.035,Math.min(Math.max(halfU,halfV)*.24,tall/11));
        spacing=thick*2.3;
        finger=(halfU+halfV)*2.1+thick*6;
        palmLength=halfU*2+thick*2;palmHalf=thick*.6;
        double startV=-(halfV+thick+FistGrip.GAP*2);
        for(int i=0;i<4;i++) {
            height[i]=(1.5-i)*spacing;
            wrap(u[i],v[i],palmLength*.5+FistGrip.GAP,startV,finger*LENGTHS[i],1);
        }
        // the thumb up by the index finger, round the other way, as a hand holds anything standing (the arm comes from above)
        height[4]=1.1*spacing;
        wrap(u[4],v[4],-(palmLength*.5+FistGrip.GAP),startV,finger*.72,-1);
    }

    private void wrap(double[] us,double[] vs,double pu,double pv,double length,int way) {
        double heading=0;us[0]=pu;vs[0]=pv;int k=1;
        for(int joint=0;joint<3;joint++) {
            double part=length*PARTS[joint],bend=-1;
            for(double b=0;b<=MOST+1e-9;b+=.02) {
                if(!clear(pu,pv,heading+b,part,way)){if(b>0)break;continue;}
                bend=b;
            }
            if(bend<0){for(;k<FistGrip.POINTS;k++){us[k]=pu;vs[k]=pv;}return;}
            heading+=bend;
            double du=Math.cos(heading)*way,dv=Math.sin(heading);
            for(int q=0;q<4;q++,k++){pu+=du*part/4;pv+=dv*part/4;us[k]=pu;vs[k]=pv;}
        }
    }

    private boolean clear(double pu,double pv,double heading,double part,int way) {
        double du=Math.cos(heading)*way,dv=Math.sin(heading),gap=thick+FistGrip.GAP;
        int steps=Math.max(24,(int)Math.ceil(part/(thick*.2)));
        // Distance to a convex rectangle is convex along the phalange. Find its closest
        // discrete sample without walking every sample; retain the original solver's result.
        double limit=gap*gap;
        if(distanceSquared(pu,pv,du,dv,part,steps,1)<limit
                ||distanceSquared(pu,pv,du,dv,part,steps,steps)<limit)return false;
        int low=1,high=steps;
        while(low<high) {
            int middle=(low+high)>>>1;
            double here=distanceSquared(pu,pv,du,dv,part,steps,middle);
            double next=distanceSquared(pu,pv,du,dv,part,steps,middle+1);
            if(here<limit||next<limit)return false;
            if(here<=next)high=middle;else low=middle+1;
        }

        return true;
    }
    private double distanceSquared(double pu,double pv,double du,double dv,double part,int steps,int sample) {
        double t=part*sample/steps;
        double dx=Math.max(0,Math.abs(pu+du*t)-halfU),dy=Math.max(0,Math.abs(pv+dv*t)-halfV);
        return dx*dx+dy*dy;
    }

}
