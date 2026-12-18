package com.zmftechnologies.marvelai.client.render;

import com.zmftechnologies.marvelai.ai.AiPlayerEntity;
import net.minecraft.client.Minecraft;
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

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Renders AI inhabitants with the real player model, armor and held items. Skins imported in the
 * launher's Character Creator are delivered as the generated "ZMF Marvel Skins" resource pack at
 * assets/zmf_marvel/textures/entity/skins/&lt;username&gt;.png; otherwise a default player skin is used.
 */
public class AiPlayerRenderer extends HumanoidMobRenderer<AiPlayerEntity, AvatarRenderState, PlayerModel> {
	private static final Map<String, PlayerSkin> CACHE = new HashMap<>();

	public AiPlayerRenderer(EntityRendererProvider.Context ctx) {
		super(ctx, new PlayerModel(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
		addLayer(new HumanoidArmorLayer<>(this,
				ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), part -> new PlayerModel(part, false)),
				ctx.getEquipmentRenderer()));
	}

	@Override public AvatarRenderState createRenderState() { return new AvatarRenderState(); }

	@Override
	public void extractRenderState(AiPlayerEntity e, AvatarRenderState s, float partial) {
		super.extractRenderState(e, s, partial);
		s.skin = skinFor(e);
	}

	@Override
	public Identifier getTextureLocation(AvatarRenderState s) { return s.skin.body().texturePath(); }

	static PlayerSkin skinFor(AiPlayerEntity e) {
		String user = e.username().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
		return CACHE.computeIfAbsent(user + (e.slim() ? ":s" : ""), k -> {
			Identifier tex = Identifier.fromNamespaceAndPath("zmf_marvel", "textures/entity/skins/" + user + ".png");
			if (Minecraft.getInstance().getResourceManager().getResource(tex).isPresent())
				return new PlayerSkin(new ClientAsset.ResourceTexture(tex, tex), null, null, e.slim() ? PlayerModelType.SLIM : PlayerModelType.WIDE, true);
			return DefaultPlayerSkin.get(e.getUUID());
		});
	}

	public static void clearCache() { CACHE.clear(); }
}
