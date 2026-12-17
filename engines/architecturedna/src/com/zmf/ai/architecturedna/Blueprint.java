package com.zmf.ai.architecturedna;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ZMF ArchitectureDNA blueprint (schema 1). A blueprint is a list of build stages, each made
 * of parametric parts (floors, walls, roofs, rooms, towers...) that reference material
 * ROLES rather than fixed blocks. MaterialResolver maps roles to whatever blocks the world
 * and inventory can actually provide.
 */
public final class Blueprint {
    public int schemaVersion = 1;
    public String id;
    public String name;
    public String hero = "";
    public String description = "";
    /** surface | underground | elevated */
    public String siteType = "surface";
    public int width, depth, height;
    public int minScale = 1, maxScale = 2;
    public Map<String, Material> materials = new LinkedHashMap<>();
    public List<Stage> stages = new ArrayList<>();
    public List<String> rooms = new ArrayList<>();
    public List<String> functional = new ArrayList<>();

    public static final class Material {
        /** Preferred block ids, best first. */
        public List<String> preferred = new ArrayList<>();
        /** Cheap fallbacks that are almost always obtainable. */
        public List<String> fallback = new ArrayList<>();
    }

    public static final class Stage {
        public String name;
        public String description = "";
        public List<Part> parts = new ArrayList<>();
    }

    /**
     * shape: floor | walls | box | hollow_box | clear | roof_flat | roof_pyramid | pillar |
     *        door | window_row | stairs_up | platform | single
     */
    public static final class Part {
        public String shape;
        public String role;
        public int x, y, z, w = 1, h = 1, d = 1;
        /** Window spacing for window_row; facing for door/stairs (north/south/east/west). */
        public int spacing = 2;
        public String facing = "south";
        public String note = "";
    }
}
