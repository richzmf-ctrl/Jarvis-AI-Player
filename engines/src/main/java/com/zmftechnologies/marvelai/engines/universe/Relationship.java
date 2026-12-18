package com.zmftechnologies.marvelai.engines.universe;

/** ZMF RelationshipDNA V1 — a persistent directed relationship between two characters. */
public final class Relationship {
	public enum Type { FRIEND, BEST_FRIEND, FAMILY, SIBLING, TEAMMATE, ALLY, RIVAL, ENEMY, MENTOR, STUDENT, NEUTRAL }

	public Type type = Type.NEUTRAL;
	/** -100 (hatred) .. +100 (devotion). */
	public double affinity;
	public int sharedExperiences;
	public String lastInteraction = "";

	public Relationship() {}
	public Relationship(Type type, double affinity) { this.type = type; this.affinity = affinity; }

	/** Records an interaction; affinity drifts and the label evolves unless it is a fixed family bond. */
	public void interact(double delta, String what) {
		affinity = Math.max(-100, Math.min(100, affinity + delta));
		sharedExperiences++;
		lastInteraction = what;
		if (type == Type.FAMILY || type == Type.SIBLING || type == Type.MENTOR || type == Type.STUDENT) return;
		if (affinity >= 70) type = Type.BEST_FRIEND;
		else if (affinity >= 30) type = type == Type.TEAMMATE ? Type.TEAMMATE : Type.FRIEND;
		else if (affinity <= -60) type = Type.ENEMY;
		else if (affinity <= -25) type = Type.RIVAL;
		else if (type == Type.BEST_FRIEND || type == Type.FRIEND || type == Type.ENEMY || type == Type.RIVAL) type = Type.NEUTRAL;
	}
}
