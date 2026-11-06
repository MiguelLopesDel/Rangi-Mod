package io.github.miguellopesdel.rangi.germination;

/** Stored nutrients set the potential; loaded, fed growth slowly turns it into fighting strength. */
final class AncestralDevelopment {
    private static final double RATE_PER_SECOND=.001;
    static double lifePotential(ColossalTrees.Tree t){return t.biomass/25000.0+t.offensive/5000.0;}
    static double lifePower(ColossalTrees.Tree t){return Math.min(Math.max(0,t.development),lifePotential(t));}
    static double attackPower(ColossalTrees.Tree t){return Math.min(Math.max(0,t.development),t.biomass/50000.0+t.offensive/5000.0);}
    static void tick(ColossalTrees.Tree t){
        if(t.growthPaused||t.dead)return;
        if(++t.developmentTicks<20)return;
        t.developmentTicks=0;advance(t);
    }
    /** One loaded second. No catch-up on reload, and bulk absorption cannot skip maturation. */
    static void advance(ColossalTrees.Tree t){
        if(t.growthPaused||t.dead||t.fuel<=0)return;
        double delta=Math.min(Math.max(0,lifePotential(t)-t.development),(1+t.development)*Math.expm1(RATE_PER_SECOND*(AncestralConsciousness.reserve(t,"vegetation")>0?1:.5)));
        delta=Math.min(delta,t.fuel/25.0);if(!(delta>0))return;
        double life=AncestralEcology.maxLife(t),seed=AncestralEcology.maxSeedLife(t);
        AncestralConsciousness.spend(t,"vegetation",1);
        t.development+=delta;t.fuel-=Math.min(t.fuel,Math.max(1,(int)Math.ceil(delta*25)));
        t.life=Math.min(AncestralEcology.maxLife(t),t.life+AncestralEcology.maxLife(t)-life);
        t.seedLife=Math.min(AncestralEcology.maxSeedLife(t),t.seedLife+AncestralEcology.maxSeedLife(t)-seed);
    }
    private AncestralDevelopment(){}
}
