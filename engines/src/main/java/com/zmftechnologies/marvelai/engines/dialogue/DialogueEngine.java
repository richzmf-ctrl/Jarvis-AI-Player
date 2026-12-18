package com.zmftechnologies.marvelai.engines.dialogue;

import com.zmftechnologies.marvelai.engines.brain.Objective;
import com.zmftechnologies.marvelai.engines.brain.Personality;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import com.zmftechnologies.marvelai.engines.universe.Relationship;

import java.util.List;
import java.util.Random;

/**
 * ZMF VoiceDNA V1 (text layer) — deterministic contextual dialogue grounded in the character's real
 * memories, relationships and current objective. A local model can replace these lines when present.
 */
public final class DialogueEngine {
	private final Random random;

	public DialogueEngine(long seed) { this.random = new Random(seed); }

	private String pick(List<String> l) { return l.get(random.nextInt(l.size())); }

	public String greet(AiCharacterState self, String otherName, Relationship r) {
		Personality p = Personality.of(self.profile);
		String base = switch (r.type) {
			case FAMILY, SIBLING -> pick(List.of("Hey " + otherName + "! Good to see family around here.", otherName + "! Want to team up for a bit?"));
			case BEST_FRIEND -> pick(List.of(otherName + "!! My favourite person in this universe.", "There you are, " + otherName + ". I saved you a spot."));
			case FRIEND, TEAMMATE, ALLY -> pick(List.of("Hey " + otherName + ", how's it going?", "Yo " + otherName + "!"));
			case RIVAL -> pick(List.of("Oh. It's you, " + otherName + ".", otherName + ", my base is still bigger than yours."));
			case ENEMY -> pick(List.of("Stay away from my stuff, " + otherName + ".", "Keep walking, " + otherName + "."));
			default -> pick(List.of("Hi " + otherName + ".", "Hello there, " + otherName + "."));
		};
		if (p.humor() > 0.75 && random.nextDouble() < 0.4) base += " " + pick(List.of("Don't step on my crops this time.", "I only died twice today, new record.", "Creepers fear me. Probably."));
		if (r.sharedExperiences > 3 && !r.lastInteraction.isEmpty() && random.nextDouble() < 0.5)
			base += " Remember when we " + r.lastInteraction + "?";
		return base;
	}

	public String announce(Objective o, AiCharacterState self) {
		return switch (o) {
			case GATHER_WOOD -> pick(List.of("Going to chop some trees.", "Need more wood, brb."));
			case CRAFT_GEAR -> pick(List.of("Time to craft better tools.", "Upgrading my gear."));
			case MINE_STONE -> "Heading down to mine some stone.";
			case MINE_ORE -> pick(List.of("Going ore hunting.", "Looking for iron. Wish me luck."));
			case SMELT -> "Smelting my iron.";
			case HUNT_FOOD -> pick(List.of("I'm getting hungry, going hunting.", "Anyone else starving? Going to find food."));
			case BUILD_SHELTER -> "Building myself a house before night.";
			case BUILD_HEADQUARTERS -> "Starting work on my headquarters!";
			case DEFEND -> pick(List.of("Mob! I've got this.", "Hostile incoming!"));
			case PROTECT_ALLY -> "Hang on, I'm coming to help!";
			case RETREAT_HEAL -> "I'm low on health, backing off!";
			case EXPLORE -> pick(List.of("Going exploring.", "I wonder what's over that hill."));
			case PURSUE_POWER -> "I have enough Power Cores to unlock something new.";
			case SOCIALIZE -> "Going to go hang out for a bit.";
			default -> "";
		};
	}

	public String requestResource(String item, String friendName) {
		return pick(List.of("Hey " + friendName + ", do you have any spare " + item + "?", friendName + ", could you lend me some " + item + "?"));
	}

	public String missionInvite(String friendName, String mission) {
		return pick(List.of(friendName + ", want to come " + mission + " with me?", "Mission time, " + friendName + ": " + mission + ". You in?"));
	}

	public String reactDeath(AiCharacterState self, String cause) {
		return pick(List.of("Ugh, " + cause + " got me. Heading back.", "That " + cause + " was rude. Respawning."));
	}
}
