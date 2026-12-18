package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Version adapter: detects Minecraft releases (Mojang manifest), the Java each needs, Fabric Loader / Fabric API
 * availability and whether a Marvel runtime exists for it. Nothing is assumed compatible just because it is newer.
 */
public final class VersionService {
	public static final String MOJANG_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
	public static final String FABRIC_META = "https://meta.fabricmc.net/v2";
	public static final String FABRIC_API_METADATA = "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml";

	public enum Support {
		SUPPORTED("Supported — Marvel runtime built and tested for this version"),
		UNTESTED_PATCH("Same 26.x line as the runtime's target; declared compatible but not tested"),
		UNSUPPORTED("Unsupported — no Marvel runtime has been built for this version");
		public final String label;
		Support(String label) { this.label = label; }
	}

	public record McVersion(String id, String type, String releaseTime, String detailsUrl) {}

	public record Compatibility(String minecraft, Support support, Integer javaMajor, boolean fabricLoaderAvailable,
								String fabricApi, String note) {}

	/** Pure rule (unit tested): the runtime declares {@code minecraft ~26.4}, i.e. 26.4 and 26.4.x only. */
	public static Support evaluate(String mcVersion, String runtimeTarget) {
		if (mcVersion == null) return Support.UNSUPPORTED;
		if (mcVersion.equals(runtimeTarget)) return Support.SUPPORTED;
		if (mcVersion.startsWith(runtimeTarget + ".") && mcVersion.substring(runtimeTarget.length() + 1).matches("\\d+"))
			return Support.UNTESTED_PATCH;
		return Support.UNSUPPORTED;
	}

	/** Java 26.x releases from Mojang's manifest, newest first. */
	public List<McVersion> releases26x() throws IOException {
		JsonObject m = Net.getJson(MOJANG_MANIFEST).getAsJsonObject();
		List<McVersion> out = new ArrayList<>();
		for (JsonElement e : m.getAsJsonArray("versions")) {
			JsonObject v = e.getAsJsonObject();
			String id = v.get("id").getAsString();
			if ("release".equals(v.get("type").getAsString()) && id.startsWith("26."))
				out.add(new McVersion(id, "release", v.get("releaseTime").getAsString(), v.get("url").getAsString()));
		}
		return out;
	}

	public Integer requiredJava(McVersion v) {
		try {
			JsonObject d = Net.getJson(v.detailsUrl()).getAsJsonObject();
			return d.has("javaVersion") ? d.getAsJsonObject("javaVersion").get("majorVersion").getAsInt() : null;
		} catch (IOException e) { return null; }
	}

	public boolean fabricLoaderAvailable(String mc) {
		try {
			JsonArray a = Net.getJson(FABRIC_META + "/versions/loader/" + mc).getAsJsonArray();
			return !a.isEmpty();
		} catch (Exception e) { return false; }
	}

	/** Newest Fabric API build published for {@code mc} (e.g. 0.169.4+26.4), or null. */
	public static String newestFabricApi(String metadataXml, String mc) {
		Matcher m = Pattern.compile("<version>([^<]+\\+" + Pattern.quote(mc) + ")</version>").matcher(metadataXml);
		String best = null;
		while (m.find()) if (best == null || compareDotted(m.group(1), best) > 0) best = m.group(1);
		return best;
	}

	static int compareDotted(String a, String b) {
		String[] x = a.split("[+]")[0].split("\\."), y = b.split("[+]")[0].split("\\.");
		for (int i = 0; i < Math.max(x.length, y.length); i++) {
			int p = i < x.length ? parse(x[i]) : 0, q = i < y.length ? parse(y[i]) : 0;
			if (p != q) return Integer.compare(p, q);
		}
		return 0;
	}

	private static int parse(String s) { try { return Integer.parseInt(s.replaceAll("\\D.*", "")); } catch (Exception e) { return 0; } }

	public Compatibility check(McVersion v, String runtimeTarget) {
		Support s = evaluate(v.id(), runtimeTarget);
		boolean loader = fabricLoaderAvailable(v.id());
		String api = null;
		try { api = newestFabricApi(Net.getString(FABRIC_API_METADATA), v.id()); } catch (IOException ignored) { }
		String note = s == Support.SUPPORTED ? "Ready to install" : !loader ? "Fabric Loader is not available for this version yet" : s.label;
		return new Compatibility(v.id(), s, requiredJava(v), loader, api, note);
	}
}
