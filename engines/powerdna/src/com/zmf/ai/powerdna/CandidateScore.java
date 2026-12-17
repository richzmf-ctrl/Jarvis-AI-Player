package com.zmf.ai.powerdna;

import java.util.ArrayList;
import java.util.List;

public final class CandidateScore {
    public String item;
    public String slot;
    public double ability, effectiveness, obtainability, compatibility, efficiency, visual, total;
    public boolean inInventory;
    public boolean feasible;
    public double planCost;
    public List<String> abilitiesCovered = new ArrayList<>();
    public List<String> unverifiedAbilities = new ArrayList<>();
    public List<String> enchantments = new ArrayList<>();
    public String reason = "";
    public boolean fromMod;

    @Override public String toString() {
        return String.format("%s %s total=%.3f [abil %.2f eff %.2f obt %.2f comp %.2f res %.2f vis %.2f]", slot, item, total, ability, effectiveness, obtainability, compatibility, efficiency, visual);
    }
}
