package com.zmf.ai.moddna;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/** Fingerprint of the installed mod set; a change triggers an ItemDNA rebuild and PowerDNA re-match. */
public final class ModSet {
    private ModSet() {}

    public static String fingerprint(Collection<ModInfo> mods) {
        List<String> parts = mods.stream().map(m -> m.id + "@" + m.version).sorted().collect(Collectors.toList());
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(parts.hashCode());
        }
    }
}
