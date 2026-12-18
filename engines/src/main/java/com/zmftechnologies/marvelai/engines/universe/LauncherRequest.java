package com.zmftechnologies.marvelai.engines.universe;

/**
 * zmf-marvel/request.json — a one-shot action the launcher asks the runtime to perform the next time the
 * singleplayer owner joins a world (e.g. "Become God Emperor Doom" from the launcher's featured action). The
 * launcher only writes it after the user has confirmed; the runtime deletes it once applied.
 */
public final class LauncherRequest {
	public boolean becomeGodEmperor;
	public String switchHero = "";
	public String controlMode = "";
	public long createdAt = System.currentTimeMillis();

	/** Requests older than this are ignored so a forgotten request never surprises the player weeks later. */
	public static final long MAX_AGE_MS = 7L * 24 * 3600 * 1000;

	public boolean expired(long now) { return now - createdAt > MAX_AGE_MS; }
	public boolean isEmpty() { return !becomeGodEmperor && (switchHero == null || switchHero.isBlank()) && (controlMode == null || controlMode.isBlank()); }
}
