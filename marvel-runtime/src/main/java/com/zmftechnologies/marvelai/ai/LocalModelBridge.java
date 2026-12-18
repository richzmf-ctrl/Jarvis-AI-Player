package com.zmftechnologies.marvelai.ai;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import com.zmftechnologies.marvelai.engines.language.LocalModelClient;

import java.util.List;

/**
 * Optional free local language model (llama.cpp server started by the launcher's Local AI page).
 * One shared model serves every character; each character contributes only a small bounded context
 * (profile, last memories, relationship). Replies are plain chat text and never execute anything.
 */
public final class LocalModelBridge {
	private final LocalModelClient client;

	public LocalModelBridge(String url) { this.client = new LocalModelClient(url); }

	public void reply(AiPlayerEntity e, AiCharacterState s, String userName, String message) {
		if (!client.mayTry()) { fallback(e, s, userName); return; }
		List<String> mem = s.memories.subList(Math.max(0, s.memories.size() - 6), s.memories.size());
		String prompt = "You are " + s.profile.name + ", a fictional AI character living in a Minecraft survival world. "
				+ "Personality: " + s.profile.traits + ". Hero identity: " + (s.profile.heroId.isEmpty() ? "none" : s.profile.heroId) + ". "
				+ "Current activity: " + s.currentObjective + ". Recent memories: " + String.join("; ", mem) + ".\n"
				+ "Reply in one short, friendly chat message (max 25 words), in character, no emojis.\n"
				+ userName + ": " + message + "\n" + s.profile.name + ":";
		client.complete(prompt, 60).thenAccept(r -> {
			String text = r.map(t -> t.split("\n")[0].trim()).filter(t -> !t.isEmpty()).orElse(null);
			if (text == null) fallback(e, s, userName);
			else MarvelRuntime.smp().reply(e, text.length() > 200 ? text.substring(0, 200) : text);
		});
	}

	private void fallback(AiPlayerEntity e, AiCharacterState s, String userName) {
		MarvelRuntime.smp().reply(e, new com.zmftechnologies.marvelai.engines.dialogue.DialogueEngine(e.getRandom().nextLong())
				.greet(s, userName, s.relationshipWith("user")));
	}
}
