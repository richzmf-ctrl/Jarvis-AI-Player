package com.zmf.ai.mod.task;

import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.mod.Agent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/**
 * Equips items through ordinary inventory clicks: armour into armour slots (swapping out the
 * old piece), a shield into the off hand, a weapon into the hotbar.
 */
public final class EquipTask extends Task {
    private final Map<String, String> wanted; // slot -> item id (empty map = best available)
    private boolean done;

    public EquipTask(Map<String, String> wanted) { this.wanted = wanted; }

    @Override public String describe() { return "Equip gear"; }

    @Override
    protected Status run(Agent a) {
        if (done) return Status.SUCCESS;
        if (a.player().containerMenu != a.player().inventoryMenu) a.player().closeContainer();
        var kb = a.rt.kb();
        String[][] armor = {{"head", "5"}, {"chest", "6"}, {"legs", "7"}, {"feet", "8"}};
        EquipmentSlot[] es = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        EquipSlot[] eqs = {EquipSlot.HEAD, EquipSlot.CHEST, EquipSlot.LEGS, EquipSlot.FEET};
        for (int k = 0; k < 4; k++) {
            String want = wanted.get(armor[k][0]);
            ItemStack worn = a.player().getItemBySlot(es[k]);
            double wornScore = worn.isEmpty() ? -1 : score(kb == null ? null : kb.item(Agent.id(worn)));
            int src = -1; double srcScore = wornScore;
            var inv = a.player().getInventory();
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty()) continue;
                String id = Agent.id(s);
                ItemRecord r = kb == null ? null : kb.item(id);
                if (r == null || r.equipSlot != eqs[k]) continue;
                double sc = want != null && want.equals(id) ? 1e6 : score(r);
                if (sc > srcScore) { srcScore = sc; src = i; }
            }
            if (src >= 0) {
                InventoryMenu menu = a.player().inventoryMenu;
                int ms = a.menuSlotFor(menu, src);
                int armorSlot = Integer.parseInt(armor[k][1]);
                a.click(menu, ms, 0, ContainerInput.PICKUP);
                a.click(menu, armorSlot, 0, ContainerInput.PICKUP);
                if (!menu.getCarried().isEmpty()) a.click(menu, ms, 0, ContainerInput.PICKUP);
            }
        }
        String off = wanted.get("offhand");
        if (off != null && !Agent.id(a.player().getOffhandItem()).equals(off)) {
            int src = a.findInventory(s -> Agent.id(s).equals(off));
            if (src >= 0) {
                InventoryMenu menu = a.player().inventoryMenu;
                int ms = a.menuSlotFor(menu, src);
                a.click(menu, ms, 40, ContainerInput.SWAP);
            }
        }
        String main = wanted.get("mainhand");
        if (main != null) a.holdItem(main);
        done = true;
        return Status.RUNNING;
    }

    static double score(ItemRecord r) {
        if (r == null) return 0;
        return r.attr("armor") * 10 + r.attr("armor_toughness") * 4 + r.attr("knockback_resistance") * 10 + r.defense;
    }
}
