package com.zmf.ai.marvel;

import com.zmf.ai.marvel.net.MarvelNet;
import com.zmf.ai.marvel.smp.AiPlayerEntity;
import com.zmf.ai.marvel.smp.SmpManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/**
 * Common entrypoint (runs on the integrated server inside the iOS app, or on a dedicated server):
 * registers the AI player entity, the network payloads and the server hooks.
 */
public final class MarvelMod implements ModInitializer {
    public static final String NS = "zmf_marvel";
    public static final Identifier AI_PLAYER_ID = Identifier.fromNamespaceAndPath(NS, "ai_player");
    public static final EntityType<AiPlayerEntity> AI_PLAYER = Registry.register(BuiltInRegistries.ENTITY_TYPE, AI_PLAYER_ID,
            EntityType.Builder.<AiPlayerEntity>of(AiPlayerEntity::new, MobCategory.MISC).sized(0.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10)
                    .build(ResourceKey.create(Registries.ENTITY_TYPE, AI_PLAYER_ID)));

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(AI_PLAYER, AiPlayerEntity.attributes());
        MarvelNet.register();
        MarvelServer ms = MarvelServer.get();
        ServerPlayNetworking.registerGlobalReceiver(MarvelNet.Act.TYPE, (payload, ctx) -> ctx.server().execute(() -> ms.handle(ctx.player(), payload.json())));
        ServerLifecycleEvents.SERVER_STARTED.register(ms::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> ms.stop());
        ServerTickEvents.END_SERVER_TICK.register(ms::tick);
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> ms.onEntityLoad(e));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(ms::allowDamage);
        ServerMessageEvents.CHAT_MESSAGE.register((msg, sender, type) -> {
            if (ms.running()) SmpManager.get().onPlayerChat(sender, msg.signedContent());
        });
        // Lifesteal SMP rule (AI characters): a kill grants a heart, death costs one.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, src) -> {
            if (!ms.running() || !"lifesteal".equals(ms.universe().info.preset)) return;
            if (entity instanceof AiPlayerEntity && src.getEntity() instanceof AiPlayerEntity killer) Lifesteal.transfer(killer);
        });
    }

    static final class Lifesteal {
        static final Identifier ID = Identifier.fromNamespaceAndPath(NS, "lifesteal");
        static void transfer(AiPlayerEntity killer) {
            var inst = killer.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (inst == null) return;
            var cur = inst.getModifier(ID);
            double v = (cur == null ? 0 : cur.amount()) + 2;
            if (cur != null) inst.removeModifier(ID);
            inst.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(ID, Math.min(20, v), net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            MarvelServer.get().history("lifesteal", killer.getDisplayName().getString() + " stole a heart", java.util.List.of(killer.characterId()));
        }
    }
}
