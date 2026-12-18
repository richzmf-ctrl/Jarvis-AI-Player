package com.zmftechnologies.marvelai.util;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * ZMF HollywoodDNA V1 — server-authored cinematic effects. Every effect is emitted from the same code
 * path that applies the gameplay result, so visuals are always synchronised with real events.
 * Particle density scales with the per-world performance preset.
 */
public final class Fx {
	private Fx() {}

	/** 0.25 (Potato) .. 2.0 (Hollywood Ultra). Set from the universe performance preset. */
	public static double density = 1.0;

	public static int n(int base) { return Math.max(1, (int) Math.round(base * density)); }

	public static DustParticleOptions dust(int rgb, float size) { return new DustParticleOptions(rgb, size); }

	public static void burst(ServerLevel l, ParticleOptions p, Vec3 at, int count, double spread, double speed) {
		l.sendParticles(p, at.x, at.y, at.z, n(count), spread, spread, spread, speed);
	}

	/** Particle beam from a to b (energy beams, repulsors, unibeam, life-force streams). */
	public static void beam(ServerLevel l, Vec3 a, Vec3 b, int rgb, float size, double step) {
		Vec3 d = b.subtract(a);
		double len = d.length();
		if (len < 0.01) return;
		Vec3 u = d.scale(1 / len);
		double s = step / Math.max(0.25, density);
		DustParticleOptions dust = dust(rgb, size);
		for (double t = 0; t <= len; t += s) {
			Vec3 p = a.add(u.scale(t));
			l.sendParticles(dust, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
		}
	}

	/** Expanding horizontal ring — shockwaves, landing impacts, pulses. */
	public static void ring(ServerLevel l, Vec3 c, double radius, int rgb, int points) {
		DustParticleOptions dust = dust(rgb, 1.6f);
		int pts = n(points);
		for (int i = 0; i < pts; i++) {
			double a = Math.PI * 2 * i / pts;
			l.sendParticles(dust, c.x + Math.cos(a) * radius, c.y + 0.1, c.z + Math.sin(a) * radius, 1, 0, 0.05, 0, 0);
		}
	}

	/** Animated shockwave: rings expanding over several ticks. */
	public static void shockwave(ServerLevel l, Vec3 c, double maxRadius, int rgb) {
		Scheduler.repeat(0, 8, t -> {
			ring(l, c, maxRadius * (t + 1) / 8.0, rgb, 24 + t * 6);
			if (t == 0) burst(l, ParticleTypes.EXPLOSION, c, 1, 0, 0);
			return true;
		});
	}

	/** Swirling sphere of energy — chaos spheres, Power Cores, charging effects. */
	public static void sphere(ServerLevel l, Vec3 c, double r, int rgb, int points, int tick) {
		DustParticleOptions dust = dust(rgb, 1.2f);
		int pts = n(points);
		for (int i = 0; i < pts; i++) {
			double phi = Math.acos(1 - 2 * (i + 0.5) / pts);
			double theta = Math.PI * (1 + Math.sqrt(5)) * i + tick * 0.35;
			l.sendParticles(dust, c.x + r * Math.sin(phi) * Math.cos(theta), c.y + r * Math.cos(phi), c.z + r * Math.sin(phi) * Math.sin(theta), 1, 0, 0, 0, 0);
		}
	}

	public static void sound(ServerLevel l, Vec3 at, SoundEvent s, float vol, float pitch) {
		l.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, vol, pitch);
	}

	public static void title(ServerPlayer p, Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
		p.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
		p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
		p.connection.send(new ClientboundSetTitleTextPacket(title));
	}
}
