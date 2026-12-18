package com.zmftechnologies.marvelai.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import com.zmftechnologies.marvelai.client.ClientState;
import com.zmftechnologies.marvelai.client.gui.Cmd;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

/**
 * ZMF LivingPlayer AI V4 — drives the user's real character through the same inputs a human uses
 * (movement keys, look direction, attack/use), so everything it does is ordinary legitimate gameplay.
 *
 * Modes: MANUAL, ASSISTANT (auto-eat + auto-defend), SHARED (assistant, and plays when you idle),
 * AUTONOMOUS (plays for you), OBSERVER (cinematic camera on an AI), ASCENSION (autonomous with the goal
 * of becoming God Emperor Doom: gathers Core resources, converts XP and unlocks powers).
 * Emergency takeover: G, or pressing any physical movement key, instantly returns full manual control.
 */
public final class Autopilot {
	private static String mode = "MANUAL";
	private static final Set<KeyMapping> HELD = new HashSet<>();
	private static BlockPos target;
	private static long lastUserInput, nextScan, nextProgression, eatUntil;
	private static int stuck;
	private static Vec3 lastPos = Vec3.ZERO;

	private Autopilot() {}

	public static String mode() { return mode; }

	public static void setMode(String m) {
		Minecraft mc = Minecraft.getInstance();
		if (m.equals("OBSERVER")) {
			var ai = ClientState.ai();
			if (!ai.isEmpty()) Cmd.run("marvel observe " + ai.get(0).getAsJsonObject().get("name").getAsString());
		} else if (mode.equals("OBSERVER")) Cmd.run("marvel observe stop");
		mode = m;
		releaseAll();
		Cmd.run("marvel control " + m);
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal("AI Controller: " + m).withColor(m.equals("MANUAL") ? 0xAAAAAA : 0x39FF6A));
	}

	/** Natural-language instruction; the server validates it into an intent. */
	public static void instruct(String text) { Cmd.run("marvel ask " + text); }

	public static void emergencyTakeover() {
		if (!mode.equals("MANUAL")) setMode("MANUAL");
	}

	private static boolean physicallyDown(KeyMapping k) {
		InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(k);
		return key.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(key.getValue());
	}

	private static void hold(KeyMapping k, boolean down) {
		k.setDown(down);
		if (down) HELD.add(k); else HELD.remove(k);
	}

	private static void releaseAll() {
		for (KeyMapping k : HELD) k.setDown(false);
		HELD.clear();
		target = null;
	}

	public static void tick(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || mc.level == null) return;
		String serverMode = ClientState.str("control");
		if (!serverMode.isEmpty() && !serverMode.equals(mode)) { mode = serverMode; releaseAll(); }   // natural-language changes
		if (mode.equals("MANUAL") || mode.equals("OBSERVER")) return;
		long now = mc.level.getGameTime();
		var o = mc.options;
		boolean userMoving = physicallyDown(o.keyUp) || physicallyDown(o.keyDown) || physicallyDown(o.keyLeft) || physicallyDown(o.keyRight) || physicallyDown(o.keyJump);
		if (userMoving) {
			lastUserInput = now;
			if (mode.equals("AUTONOMOUS") || mode.equals("ASCENSION")) { emergencyTakeover(); return; }
		}
		if (mc.gui.screen() != null) { releaseAll(); return; }
		// ---------- assistant layer (all non-manual modes)
		if (eat(mc, p, now)) return;
		LivingEntity threat = nearestHostile(mc, p, mode.equals("ASSISTANT") ? 4 : 10);
		if (threat != null) { fight(mc, p, threat); return; }
		boolean drive = mode.equals("AUTONOMOUS") || mode.equals("ASCENSION") || (mode.equals("SHARED") && now - lastUserInput > 100);
		if (!drive) { if (!HELD.isEmpty() && !userMoving) releaseAll(); return; }
		// ---------- autonomous layer
		if (mode.equals("ASCENSION") && now >= nextProgression) {
			nextProgression = now + 1200;
			Cmd.run("marvel xp convert 30 100");
			Cmd.run("marvel sacrifice minecraft:dirt");
			Cmd.run("marvel ask research every available power");
		}
		gather(mc, p, now);
	}

	private static boolean eat(Minecraft mc, LocalPlayer p, long now) {
		if (now < eatUntil) { hold(mc.options.keyUse, true); return true; }
		if (HELD.contains(mc.options.keyUse)) hold(mc.options.keyUse, false);
		if (p.getFoodData().getFoodLevel() >= 12) return false;
		var inv = p.getInventory();
		for (int slot = 0; slot < 9; slot++) {
			if (inv.getItem(slot).has(DataComponents.FOOD)) {
				inv.setSelectedSlot(slot);
				eatUntil = now + 40;
				hold(mc.options.keyUse, true);
				return true;
			}
		}
		return false;
	}

	private static LivingEntity nearestHostile(Minecraft mc, LocalPlayer p, double r) {
		LivingEntity best = null; double bd = r * r;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity le) || !(e instanceof Enemy) || !le.isAlive()) continue;
			double d = e.distanceToSqr(p);
			if (d < bd && p.hasLineOfSight(e)) { bd = d; best = le; }
		}
		return best;
	}

	private static void fight(Minecraft mc, LocalPlayer p, LivingEntity t) {
		hold(mc.options.keyAttack, false);
		lookAt(p, t.getEyePosition().add(0, -0.3, 0));
		double d = p.distanceTo(t);
		hold(mc.options.keyUp, d > 2.5);
		hold(mc.options.keySprint, d > 4);
		hold(mc.options.keyJump, p.horizontalCollision);
		if (mc.hitResult instanceof EntityHitResult eh && eh.getEntity() == t && p.getAttackStrengthScale(0.5f) > 0.9f) {
			mc.gameMode.attack(p, t);
			p.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
		}
	}

	private static void gather(Minecraft mc, LocalPlayer p, long now) {
		Predicate<BlockState> want = st -> st.is(BlockTags.LOGS);
		int logs = 0;
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(net.minecraft.tags.ItemTags.LOGS)) logs += p.getInventory().getItem(i).getCount();
		if (logs >= 32) want = st -> st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(net.minecraft.tags.BlockItemTags.COAL_ORES.block());
		if (target == null || !want.test(mc.level.getBlockState(target))) {
			if (now < nextScan) { wander(mc, p); return; }
			nextScan = now + 20;
			target = scan(mc, p, want, 16, 8);
			stuck = 0;
			if (target == null) { wander(mc, p); return; }
		}
		Vec3 c = Vec3.atCenterOf(target);
		lookAt(p, c);
		double dist = p.getEyePosition().distanceTo(c);
		boolean aimed = mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(target);
		if (dist <= 4.3 && aimed) {
			hold(mc.options.keyUp, false);
			hold(mc.options.keyAttack, true);        // vanilla continuous mining
		} else {
			hold(mc.options.keyAttack, false);
			hold(mc.options.keyUp, true);
			hold(mc.options.keyJump, p.horizontalCollision);
			if (p.position().distanceTo(lastPos) < 0.02) stuck++; else stuck = 0;
			if (stuck > 80) { target = null; nextScan = now + 40; }   // anti-loop: give up on unreachable target
			if (dist <= 4.3 && !aimed && stuck > 20) target = null;
		}
		lastPos = p.position();
	}

	private static void wander(Minecraft mc, LocalPlayer p) {
		hold(mc.options.keyAttack, false);
		hold(mc.options.keyUp, true);
		hold(mc.options.keyJump, p.horizontalCollision);
		if (p.horizontalCollision && p.tickCount % 40 == 0) p.setYRot(p.getYRot() + 90);
	}

	private static BlockPos scan(Minecraft mc, LocalPlayer p, Predicate<BlockState> want, int h, int v) {
		BlockPos o = p.blockPosition(), best = null;
		double bd = Double.MAX_VALUE;
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int dy = -v; dy <= v; dy++) for (int dx = -h; dx <= h; dx++) for (int dz = -h; dz <= h; dz++) {
			double d = dx * dx + dz * dz + dy * dy * 3;
			if (d >= bd) continue;
			m.set(o.getX() + dx, o.getY() + dy, o.getZ() + dz);
			if (want.test(mc.level.getBlockState(m))) { bd = d; best = m.immutable(); }
		}
		return best;
	}

	private static void lookAt(LocalPlayer p, Vec3 at) {
		Vec3 d = at.subtract(p.getEyePosition());
		float yaw = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
		float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
		float dy = wrap(yaw - p.getYRot());
		p.setYRot(p.getYRot() + Math.max(-20, Math.min(20, dy)));      // smooth, human-like turning
		p.setXRot(p.getXRot() + Math.max(-15, Math.min(15, pitch - p.getXRot())));
	}

	private static float wrap(float a) { a %= 360; if (a >= 180) a -= 360; if (a < -180) a += 360; return a; }
}
