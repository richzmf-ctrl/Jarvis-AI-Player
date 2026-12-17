package com.zmf.ai.powerdna;

/** User-adjustable PowerDNA scoring priorities. Defaults from the V0.1.0 specification. */
public final class PowerWeights {
    public double abilitySimilarity = 0.35;
    public double effectiveness = 0.25;
    public double obtainability = 0.15;
    public double compatibility = 0.10;
    public double resourceEfficiency = 0.10;
    public double visualSimilarity = 0.05;

    public PowerWeights normalized() {
        double t = abilitySimilarity + effectiveness + obtainability + compatibility + resourceEfficiency + visualSimilarity;
        PowerWeights w = new PowerWeights();
        if (t <= 0) return w;
        w.abilitySimilarity = abilitySimilarity / t; w.effectiveness = effectiveness / t; w.obtainability = obtainability / t;
        w.compatibility = compatibility / t; w.resourceEfficiency = resourceEfficiency / t; w.visualSimilarity = visualSimilarity / t;
        return w;
    }
}
