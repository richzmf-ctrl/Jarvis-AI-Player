package com.zmf.ai.moddna;

import java.util.ArrayList;
import java.util.List;

/** An installed mod as reported by the mod loader (Fabric's ModContainer metadata). */
public final class ModInfo {
    public String id;
    public String name;
    public String version;
    public String description = "";
    public List<String> authors = new ArrayList<>();
    public List<String> namespaces = new ArrayList<>();
    public int itemCount;
    public boolean builtin;

    public ModInfo() {}
    public ModInfo(String id, String name, String version, String description) { this.id = id; this.name = name; this.version = version; this.description = description; }
}
