package com.zmf.ai.marvel.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zmf.ai.marvel.net.MarvelNet;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The last state the server sent (once per second) plus helpers to send validated requests. */
public final class ClientState {
    private ClientState() {}
    public static volatile JsonObject sync;
    public static volatile long version;

    static void accept(String json) {
        try { sync = com.google.gson.JsonParser.parseString(json).getAsJsonObject(); version++; }
        catch (RuntimeException ignored) { }
    }

    /** True when the connected server runs the Marvel runtime (always in your own singleplayer worlds). */
    public static boolean available() {
        try { return ClientPlayNetworking.canSend(MarvelNet.Act.TYPE); } catch (RuntimeException e) { return false; }
    }

    public static void send(JsonObject o) { if (available()) ClientPlayNetworking.send(new MarvelNet.Act(o.toString())); }

    public static void op(String op, Object... kv) {
        JsonObject o = new JsonObject();
        o.addProperty("op", op);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String k = (String) kv[i]; Object v = kv[i + 1];
            if (v instanceof Boolean b) o.addProperty(k, b);
            else if (v instanceof Number n) o.addProperty(k, n);
            else if (v instanceof JsonElement e) o.add(k, e);
            else o.addProperty(k, String.valueOf(v));
        }
        send(o);
    }

    public static String nonce() { return UUID.randomUUID().toString(); }

    public static JsonObject profile() { JsonObject s = sync; return s == null || !s.has("profile") ? null : s.getAsJsonObject("profile"); }

    public static double num(JsonObject o, String k) { return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : 0; }
    public static String str(JsonObject o, String k) { return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
    public static boolean bool(JsonObject o, String k) { return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean(); }

    public static List<String> list(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o != null && o.has(k) && o.get(k).isJsonArray()) for (JsonElement e : o.getAsJsonArray(k)) out.add(e.getAsString());
        return out;
    }

    public static JsonArray arr(String k) { JsonObject s = sync; return s != null && s.has(k) && s.get(k).isJsonArray() ? s.getAsJsonArray(k) : new JsonArray(); }
    public static JsonObject obj(String k) { JsonObject s = sync; return s != null && s.has(k) && s.get(k).isJsonObject() ? s.getAsJsonObject(k) : new JsonObject(); }

    public static boolean unlocked(String id) { return list(profile(), "unlocked").contains(id); }
    public static boolean enabled(String id) { return list(profile(), "enabled").contains(id); }
    public static String status(String id) { return str(obj("status"), id).isEmpty() ? "unavailable" : str(obj("status"), id); }
}
