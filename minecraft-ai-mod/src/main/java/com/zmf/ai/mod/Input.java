package com.zmf.ai.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Drives the player only through the game's own key mappings and camera rotation, exactly as a
 * person on the touch controls would. Every press is released by {@link #releaseAll()}.
 */
public final class Input {
    private final Minecraft mc;
    private boolean forward, back, left, right, jump, sneak, sprint, attack, use;
    private float lastSetYaw = Float.NaN, lastSetPitch = Float.NaN;
    private boolean active;

    public Input(Minecraft mc) { this.mc = mc; }

    public void forward(boolean b) { forward = b; }
    public void back(boolean b) { back = b; }
    public void left(boolean b) { left = b; }
    public void right(boolean b) { right = b; }
    public void jump(boolean b) { jump = b; }
    public void sneak(boolean b) { sneak = b; }
    public void sprint(boolean b) { sprint = b; }
    public void attack(boolean b) { attack = b; }
    public void use(boolean b) { use = b; }

    public void clearMovement() { forward = back = left = right = jump = sneak = sprint = false; }
    public void clearAll() { clearMovement(); attack = use = false; }

    /** Turn the camera toward a point, at most {@code maxStep} degrees per tick (smooth, human-like). */
    public boolean lookAt(Vec3 target, float maxStep) {
        var p = mc.player;
        if (p == null) return false;
        Vec3 eye = p.getEyePosition();
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-(Mth.atan2(dy, h) * Mth.RAD_TO_DEG));
        float cy = p.getYRot(), cp = p.getXRot();
        float dyaw = Mth.wrapDegrees(yaw - cy), dpitch = pitch - cp;
        float ny = cy + Math.clamp(dyaw, -maxStep, maxStep);
        float np = Math.clamp(cp + Math.clamp(dpitch, -maxStep, maxStep), -90f, 90f);
        p.setYRot(ny); p.setXRot(np);
        p.yRotO = ny; p.xRotO = np;
        lastSetYaw = ny; lastSetPitch = np;
        return Math.abs(Mth.wrapDegrees(yaw - ny)) < 2f && Math.abs(pitch - np) < 2f;
    }

    public void setPitch(float pitch) {
        var p = mc.player;
        if (p == null) return;
        p.setXRot(pitch); p.xRotO = pitch; lastSetPitch = pitch; lastSetYaw = p.getYRot();
    }

    /** True if the camera moved since the AI last set it (the user swiped / moved the mouse). */
    public boolean cameraMovedByUser() {
        var p = mc.player;
        if (p == null || Float.isNaN(lastSetYaw)) return false;
        return Math.abs(Mth.wrapDegrees(p.getYRot() - lastSetYaw)) > 3f || Math.abs(p.getXRot() - lastSetPitch) > 3f;
    }

    public void forgetCamera() { lastSetYaw = Float.NaN; lastSetPitch = Float.NaN; }

    /** True if the user is physically holding a movement key (keyboard or the launcher's touch controls). */
    public boolean userMovementKeyHeld() {
        var o = mc.options;
        for (KeyMapping k : List.of(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump)) if (physicallyHeld(k)) return true;
        return false;
    }

    public static boolean physicallyHeld(KeyMapping k) {
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(k);
        return key.getType() == InputConstants.Type.KEYBOARD && key.getValue() > 0 && InputConstants.isKeyDown(key.getValue());
    }

    /** Apply the requested state to the key mappings. Called once per client tick while the AI drives. */
    public void apply() {
        var o = mc.options;
        active = true;
        o.keyUp.setDown(forward);
        o.keyDown.setDown(back);
        o.keyLeft.setDown(left);
        o.keyRight.setDown(right);
        o.keyJump.setDown(jump);
        o.keyShift.setDown(sneak);
        o.keySprint.setDown(sprint);
        o.keyAttack.setDown(attack);
        o.keyUse.setDown(use);
    }

    /** Emergency stop / hand-back: release every key the AI may be holding. */
    public void releaseAll() {
        clearAll();
        if (!active) return;
        var o = mc.options;
        // Release what the AI pressed, but keep any key the user is physically holding right now
        // (otherwise a takeover would swallow the user's own key press).
        for (KeyMapping k : List.of(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyAttack, o.keyUse)) k.setDown(physicallyHeld(k));
        if (mc.gameMode != null && mc.player != null) {
            if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
            if (mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        }
        active = false;
        forgetCamera();
    }

    public boolean active() { return active; }
}
