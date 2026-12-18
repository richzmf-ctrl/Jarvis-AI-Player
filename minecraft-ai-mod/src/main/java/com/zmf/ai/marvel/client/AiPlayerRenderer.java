package com.zmf.ai.marvel.client;

import com.zmf.ai.marvel.smp.AiPlayerEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.Set;

/** Renders AI characters with the player model, armor layer and one of the game's built-in player skins. */
public final class AiPlayerRenderer extends HumanoidMobRenderer<AiPlayerEntity, AvatarRenderState, PlayerModel> {
    public static final Set<String> SKINS = Set.of("steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri");

    public AiPlayerRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
        addLayer(new HumanoidArmorLayer<>(this, ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), part -> new HumanoidModel<AvatarRenderState>(part)), ctx.getEquipmentRenderer()));
    }

    @Override
    public AvatarRenderState createRenderState() { return new AvatarRenderState(); }

    @Override
    public void extractRenderState(AiPlayerEntity e, AvatarRenderState s, float pt) {
        super.extractRenderState(e, s, pt);
        s.skin = skin(e.skin());
        s.showHat = s.showJacket = s.showLeftPants = s.showRightPants = s.showLeftSleeve = s.showRightSleeve = true;
        s.showCape = false;
    }

    private static final java.util.Map<String, PlayerSkin> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    static PlayerSkin skin(String name) {
        String n = SKINS.contains(name) ? name : "steve";
        return CACHE.computeIfAbsent(n, k -> {
            Identifier tex = Identifier.withDefaultNamespace("textures/entity/player/wide/" + k + ".png");
            PlayerSkin d = DefaultPlayerSkin.getDefaultSkin();
            return new PlayerSkin(new ClientAsset.ResourceTexture(tex, tex), d.cape(), d.elytra(), PlayerModelType.WIDE, false);
        });
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState s) {
        return (s.skin == null ? skin("steve") : s.skin).body().texturePath();
    }
}
