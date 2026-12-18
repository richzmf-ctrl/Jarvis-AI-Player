package com.zmf.ai.marvel.power;

import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * HollywoodDNA V1 (server side): particle choreography for powers. Every helper is called only
 * after the gameplay action it illustrates has actually succeeded, and every particle count is
 * scaled by the PerformanceDNA particle budget ({@link #scale}).
 */
public final class Fx {
    /** 0.25 battery saver ... 1.5 Hollywood Ultra; lowered automatically when the client reports low FPS. */
    public static volatile double scale = 0.6;
    /** Particles actually requested this session (used by the performance report). */
    public static long emitted;

    private Fx() {}

    private static int n(int count) { return Math.max(1, (int) Math.round(count * scale)); }

    public static DustParticleOptions dust(int rgb, float size) { return new DustParticleOptions(rgb, size); }

    public static void burst(ServerLevel l, ParticleOptions p, Vec3 at, int count, double spread, double speed) {
        int c = n(count);
        emitted += c;
        l.sendParticles(p, at.x, at.y, at.z, c, spread, spread, spread, speed);
    }

    public static void ring(ServerLevel l, ParticleOptions p, Vec3 c, double radius, int points) {
        int k = n(points);
        emitted += k;
        for (int i = 0; i < k; i++) {
            double a = Math.PI * 2 * i / k;
            l.sendParticles(p, c.x + Math.cos(a) * radius, c.y, c.z + Math.sin(a) * radius, 1, 0, 0, 0, 0);
        }
    }

    /** Vertical ring facing the given direction (rune circles, shields). */
    public static void ringFacing(ServerLevel l, ParticleOptions p, Vec3 c, Vec3 dir, double radius, int points) {
        Vec3 d = dir.normalize();
        Vec3 up = Math.abs(d.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = d.cross(up).normalize(), v = d.cross(u).normalize();
        int k = n(points);
        emitted += k;
        for (int i = 0; i < k; i++) {
            double a = Math.PI * 2 * i / k;
            Vec3 q = c.add(u.scale(Math.cos(a) * radius)).add(v.scale(Math.sin(a) * radius));
            l.sendParticles(p, q.x, q.y, q.z, 1, 0, 0, 0, 0);
        }
    }

    public static void line(ServerLevel l, ParticleOptions p, Vec3 from, Vec3 to, double step) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        if (len < 1e-3) return;
        int k = Math.max(1, (int) (len / (step / Math.max(0.25, scale))));
        emitted += k;
        for (int i = 0; i <= k; i++) {
            Vec3 q = from.add(d.scale(i / (double) k));
            l.sendParticles(p, q.x, q.y, q.z, 1, 0.02, 0.02, 0.02, 0);
        }
    }

    public static void spiral(ServerLevel l, ParticleOptions p, Vec3 base, double radius, double height, double turns, int points, double phase) {
        int k = n(points);
        emitted += k;
        for (int i = 0; i < k; i++) {
            double t = i / (double) k;
            double a = phase + Math.PI * 2 * turns * t;
            l.sendParticles(p, base.x + Math.cos(a) * radius, base.y + height * t, base.z + Math.sin(a) * radius, 1, 0, 0, 0, 0);
        }
    }

    public static void sound(ServerLevel l, Vec3 at, SoundEvent s, float vol, float pitch) {
        l.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, vol, pitch);
    }

    public static void sound(ServerLevel l, Vec3 at, Holder<SoundEvent> s, float vol, float pitch) {
        l.playSound(null, at.x, at.y, at.z, s.value(), SoundSource.PLAYERS, vol, pitch);
    }
}
