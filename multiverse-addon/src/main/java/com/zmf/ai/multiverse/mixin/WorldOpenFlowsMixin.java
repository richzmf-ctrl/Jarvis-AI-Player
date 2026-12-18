package com.zmf.ai.multiverse.mixin;

import com.mojang.serialization.Lifecycle;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Set;

/**
 * Minecraft marks every world with datapack-defined dimensions as "experimental" and asks for a
 * backup each time it opens. The multiverse's own dimensions (and installed universe clones)
 * are that kind of dimension, so without this every multiverse world would show the warning.
 * The warning is skipped only when every non-vanilla dimension belongs to this addon; worlds
 * with any other custom dimension still get Minecraft's normal warning.
 */
@Mixin(WorldOpenFlows.class)
abstract class WorldOpenFlowsMixin {
    private static final Set<String> OWN = Set.of("minecraft", "zmf_multiverse", "zmf_clone");

    @Redirect(method = "openWorldCheckWorldStemCompatibility", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/WorldData;worldGenSettingsLifecycle()Lcom/mojang/serialization/Lifecycle;"))
    private Lifecycle zmf$ownDimensionsAreSupported(WorldData data, LevelStorageSource.LevelStorageAccess access, WorldStem stem, PackRepository packs, Runnable onCancel) {
        Lifecycle l = data.worldGenSettingsLifecycle();
        if (l == Lifecycle.stable()) return l;
        try {
            var stems = stem.registries().compositeAccess().lookupOrThrow(Registries.LEVEL_STEM);
            boolean onlyOurs = stems.listElementIds().allMatch(k -> OWN.contains(k.identifier().getNamespace()));
            boolean hasOurs = stems.listElementIds().anyMatch(k -> !k.identifier().getNamespace().equals("minecraft"));
            if (onlyOurs && hasOurs) return Lifecycle.stable();
        } catch (RuntimeException ignored) {}
        return l;
    }
}
