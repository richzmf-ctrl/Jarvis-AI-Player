package com.zmftechnologies.marvelai.engines.brain;

import com.zmftechnologies.marvelai.engines.universe.CharacterProfile;

/** ZMF PersonalityDNA V1 — trait accessors used as utility multipliers. */
public record Personality(double friendliness, double loyalty, double courage, double ambition, double curiosity,
						  double humor, double creativity, double patience, double competitiveness,
						  double independence, double cooperation, double cautiousness) {

	public static Personality of(CharacterProfile p) {
		return new Personality(p.trait("friendliness"), p.trait("loyalty"), p.trait("courage"), p.trait("ambition"),
				p.trait("curiosity"), p.trait("humor"), p.trait("creativity"), p.trait("patience"),
				p.trait("competitiveness"), p.trait("independence"), p.trait("cooperation"), p.trait("cautiousness"));
	}

	public static Personality balanced() { return new Personality(.5, .5, .5, .5, .5, .5, .5, .5, .5, .5, .5, .5); }

	/** Maps 0..1 to a multiplier 0.5..1.5 so personality shifts but never zeroes a survival need. */
	static double m(double t) { return 0.5 + t; }
}
