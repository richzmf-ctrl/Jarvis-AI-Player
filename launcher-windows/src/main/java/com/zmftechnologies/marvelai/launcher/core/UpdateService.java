package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.JsonObject;

import java.io.IOException;

/** Checks the project's GitHub releases for a newer version. Downloads are left to the user's browser. */
public final class UpdateService {
	public record Release(String tag, String name, String url, boolean newer) {}

	private UpdateService() {}

	public static Release latest() throws IOException {
		JsonObject o = Net.getJson("https://api.github.com/repos/" + BuildInfo.REPO + "/releases/latest").getAsJsonObject();
		String tag = o.get("tag_name").getAsString();
		return new Release(tag, o.has("name") && !o.get("name").isJsonNull() ? o.get("name").getAsString() : tag,
				o.get("html_url").getAsString(), isNewer(tag, BuildInfo.VERSION));
	}

	/** "v0.1.2" vs "0.1.1" → true. Non-numeric suffixes are ignored. */
	public static boolean isNewer(String tag, String current) {
		String t = tag.replaceFirst("^[vV]", "").replaceAll("[^0-9.].*$", "");
		return VersionService.compareDotted(t, current) > 0;
	}
}
