package com.zmf.ai.marvel.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.MarvelMod;
import com.zmf.ai.marvel.net.MarvelNet;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/** Client side of the Marvel runtime: menu (M), power wheel (R), cast (V), HUD, observer, water walking. */
public final class MarvelClient implements ClientModInitializer {
    private KeyMapping menuKey, wheelKey, castKey;

    @Override
    public void onInitializeClient() {
        Registry.register(BuiltInClientRegistries.ENTITY_RENDERER, MarvelMod.AI_PLAYER_ID, (net.minecraft.client.renderer.entity.EntityRendererProvider<com.zmf.ai.marvel.smp.AiPlayerEntity>) AiPlayerRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(MarvelNet.Sync.TYPE, (payload, ctx) -> ClientState.accept(payload.json()));
        ClientPlayConnectionEvents.JOIN.register((h, s, mc) -> { ClientState.sync = null; mc.execute(() -> ClientState.op("hello")); });
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { ClientState.sync = null; MarvelMenu.Observer.stop(); });
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MarvelMod.NS, "marvel"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_marvel.menu", InputConstants.KEY_M, cat));
        wheelKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_marvel.wheel", InputConstants.KEY_R, cat));
        castKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_marvel.cast", InputConstants.KEY_V, cat));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MarvelMod.NS, "hud"), g -> hud(g, null));
    }

    private void tick(Minecraft mc) {
        MarvelMenu.Observer.tick();
        while (menuKey.consumeClick()) {
            if (MarvelMenu.Observer.active()) MarvelMenu.Observer.stop();
            else mc.gui.setScreen(new MarvelMenu());
        }
        while (wheelKey.consumeClick()) if (ClientState.available()) mc.gui.setScreen(new PowerWheelScreen());
        while (castKey.consumeClick()) if (ClientState.available()) ClientState.op("cast");
        waterWalk(mc);
    }

    /** Water Walking (partial): client-side movement so you stand on water surfaces in your own game. */
    private static void waterWalk(Minecraft mc) {
        var p = mc.player;
        if (p == null || !ClientState.enabled("water_walking") || p.isShiftKeyDown() || p.getAbilities().flying) return;
        BlockPos feet = p.blockPosition();
        Vec3 v = p.getDeltaMovement();
        if (p.level().getFluidState(feet).is(FluidTags.WATER) && p.level().getFluidState(feet.above()).isEmpty()) {
            p.setDeltaMovement(v.x, Math.max(v.y, 0.12), v.z);
        } else if (p.level().getFluidState(feet.below()).is(FluidTags.WATER) && p.level().getFluidState(feet).isEmpty() && v.y < 0 && p.getY() - feet.getY() < 0.15) {
            p.setDeltaMovement(v.x, 0, v.z);
            p.setOnGround(true);
            p.resetFallDistance();
        }
    }

    private void hud(GuiGraphicsExtractor g, net.minecraft.client.DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.hud.isHidden()) return;
        var font = mc.font;
        if (MarvelMenu.Observer.active()) { MarvelMenu.Observer.hud(g, font); return; }
        var p = ClientState.profile();
        if (p == null) return;
        int w = g.guiWidth(), h = g.guiHeight();
        int x = w - 132, y = h - 58;
        double energy = ClientState.num(p, "energy"), max = Math.max(1, ClientState.num(p, "maxEnergy"));
        String hero = ClientState.str(p, "hero");
        var hx = MarvelData.get().heroes.get(hero);
        int theme = hx == null ? 0xE8B23A : hx.theme();
        g.fill(x - 4, y - 4, w - 4, y + 34, 0x90101828);
        g.fill(x - 4, y - 4, x - 2, y + 34, 0xFF000000 | theme);
        String tier = MarvelMenu.RealitySkin.overall(MarvelMenu.RealitySkin.detect(mc.player));
        String suit = hx == null || tier.equals("none") ? "" : " | " + hx.realitySkin().getOrDefault(tier, "");
        String top = String.format("%.2f cores | %s", ClientState.num(p, "cores"), hx == null ? ClientState.str(p, "mode") : hx.name()) + suit;
        if (font.width(top) > 126) top = top.substring(0, Math.min(top.length(), 26)) + "...";
        g.text(font, top, x, y, 0xFFE8B23A, true);
        g.fill(x, y + 11, x + 124, y + 16, 0xFF202838);
        g.fill(x, y + 11, x + (int) (124 * energy / max), y + 16, 0xFF6BC8FF);
        String sel = ClientState.str(p, "selected");
        var d = sel.isEmpty() ? null : MarvelData.get().power(sel);
        var cds = ClientState.obj("cooldowns");
        String s = d == null ? "R: power wheel" : d.name() + (cds.has(sel) ? " (" + (cds.get(sel).getAsInt() / 20 + 1) + "s)" : " [V]");
        g.text(font, s, x, y + 20, d == null ? 0xFFB8C0CC : 0xFF000000 | d.color(), true);
    }
}
