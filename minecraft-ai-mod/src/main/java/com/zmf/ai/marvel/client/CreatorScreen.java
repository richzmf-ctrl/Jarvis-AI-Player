package com.zmf.ai.marvel.client;

import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.power.PowerEngine;
import com.zmf.ai.marvel.smp.CharacterProfile;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.marvel.universe.Universe;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HumanDNA Character Creator. Characters are stored on the device only. A character inspired by a
 * real person is always shown with "(AI simulation)" and its relationships are simulated gameplay,
 * not a statement about the real person. Voices use the device's built-in speech voices only.
 */
public final class CreatorScreen extends Screen {
    private final Screen parent;
    private EditBox name, age, personality, interests, appearance;
    private static final List<String> SKINS = List.of("steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri");
    private static final List<String> AMBITIONS = List.of("builder", "farmer", "explorer", "superhero", "miner", "guardian", "magic");
    private static final List<String> ALIGN = List.of("hero", "neutral", "villain");
    private static final double[] LEVELS = {0.2, 0.5, 0.8};
    private int skin, relation, ambition = 3, align, power, voice = 1;
    private boolean realPerson;
    private final Map<String, Integer> traits = new LinkedHashMap<>();
    private final List<String> powers = new ArrayList<>();
    private String message = "";
    private int msgColor = RowScreen.GREY;

    public CreatorScreen(Screen parent) {
        super(Component.literal("Character Creator"));
        this.parent = parent;
        for (String t : CharacterProfile.TRAITS) traits.put(t, 1);
        powers.add("none");
        for (var d : MarvelData.get().powers.values()) if (PowerEngine.STATUS.containsKey(d.id())) powers.add(d.id());
    }

    @Override
    protected void init() {
        int x = 12, w = Math.min(200, width / 2 - 20);
        name = box(x, 40, w, "Name", name, 32);
        age = box(x, 64, 60, "Age", age, 3);
        personality = box(x, 88, w, "Personality in your words", personality, 120);
        interests = box(x, 112, w, "Interests / hobbies (comma separated)", interests, 120);
        appearance = box(x, 136, w, "Appearance notes", appearance, 120);
        cycle(x + 66, 64, w - 66, () -> "Skin: " + SKINS.get(skin), () -> skin = (skin + 1) % SKINS.size());
        cycle(x, 160, w, () -> "Relationship to you: " + CharacterProfile.RELATION_TYPES.get(relation), () -> relation = (relation + 1) % CharacterProfile.RELATION_TYPES.size());
        cycle(x, 182, w, () -> "Ambition: " + AMBITIONS.get(ambition), () -> ambition = (ambition + 1) % AMBITIONS.size());
        cycle(x, 204, w / 2 - 2, () -> "Alignment: " + ALIGN.get(align), () -> align = (align + 1) % ALIGN.size());
        cycle(x + w / 2 + 2, 204, w / 2 - 2, () -> "Voice: " + (voice == 0 ? "low" : voice == 1 ? "normal" : "high"), () -> voice = (voice + 1) % 3);
        cycle(x, 226, w, () -> "Starting power: " + (power == 0 ? "none" : MarvelData.get().power(powers.get(power)).name()), () -> power = (power + 1) % powers.size());
        cycle(x, 248, w, () -> "Inspired by a real person: " + (realPerson ? "YES (shown as AI simulation)" : "no"), () -> realPerson = !realPerson);
        int tx = width / 2 + 10, tw = Math.min(150, width / 2 - 20);
        for (int i = 0; i < CharacterProfile.TRAITS.size(); i++) {
            String t = CharacterProfile.TRAITS.get(i);
            cycle(tx, 40 + i * 21, tw, () -> t + ": " + (new String[]{"low", "medium", "high"})[traits.get(t)], () -> traits.merge(t, 1, (a, b) -> (a + b) % 3));
        }
        addRenderableWidget(Button.builder(Component.literal("Save"), b -> save(false)).bounds(width / 2 - 154, height - 26, 100, 20).build());
        Button spawn = Button.builder(Component.literal("Save & join world"), b -> save(true)).bounds(width / 2 - 50, height - 26, 120, 20).build();
        spawn.active = ClientState.available();
        addRenderableWidget(spawn);
        addRenderableWidget(Button.builder(Component.literal("< Back"), b -> minecraft.gui.setScreen(parent)).bounds(width / 2 + 74, height - 26, 80, 20).build());
    }

    private EditBox box(int x, int y, int w, String hint, EditBox old, int max) {
        EditBox b = new EditBox(font, x, y, w, 18, Component.literal(hint));
        b.setMaxLength(max);
        b.setHint(Component.literal(hint));
        if (old != null) b.setValue(old.getValue());
        addRenderableWidget(b);
        return b;
    }

    private void cycle(int x, int y, int w, java.util.function.Supplier<String> label, Runnable next) {
        Button[] ref = new Button[1];
        ref[0] = Button.builder(Component.literal(label.get()), b -> { next.run(); b.setMessage(Component.literal(label.get())); }).bounds(x, y, w, 18).build();
        addRenderableWidget(ref[0]);
    }

    private void save(boolean spawn) {
        CharacterProfile c = new CharacterProfile();
        c.name = name.getValue().trim();
        try { c.age = Math.max(1, Math.min(120, Integer.parseInt(age.getValue().trim()))); } catch (NumberFormatException e) { c.age = 25; }
        c.skin = SKINS.get(skin);
        c.personalityText = personality.getValue().trim();
        c.appearance = appearance.getValue().trim();
        for (String s : interests.getValue().split(",")) if (!s.isBlank()) c.interests.add(s.trim());
        c.relationToUser = CharacterProfile.RELATION_TYPES.get(relation);
        c.ambition = AMBITIONS.get(ambition);
        c.alignment = ALIGN.get(align);
        c.voice.pitch = voice == 0 ? 0.8f : voice == 1 ? 1.0f : 1.25f;
        c.inspiredByRealPerson = realPerson;
        for (var e : traits.entrySet()) c.traits.put(e.getKey(), LEVELS[e.getValue()]);
        if (power > 0) c.startingPowers.add(powers.get(power));
        String err = SmpManager.validate(c);
        if (err != null) { message = err; msgColor = RowScreen.RED; return; }
        if (spawn) {
            ClientState.op("create_character", "character", Universe.gson().toJsonTree(c), "spawn", true);
            minecraft.gui.setScreen(null);
        } else {
            c.id = c.name.toLowerCase().replaceAll("[^a-z0-9]+", "_") + "-" + Long.toHexString(System.nanoTime()).substring(0, 4);
            c.migrate();
            SmpManager.Collection.saveCreated(c);
            SmpManager.Collection.record(c, "", System.currentTimeMillis());
            message = "Saved " + c.displayName() + ". Use it in the Friends and Family SMP.";
            msgColor = RowScreen.GREEN;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, height, RowScreen.BG);
        g.fill(0, 0, width, 2, RowScreen.RED);
        g.centeredText(font, "Character Creator (HumanDNA)", width / 2, 8, RowScreen.GOLD);
        g.centeredText(font, "Stored only on this device. Characters inspired by real people are fictional AI simulations.", width / 2, 22, RowScreen.GREY);
        g.text(font, "Personality traits", width / 2 + 10, 30, RowScreen.GOLD, false);
        if (!message.isEmpty()) g.centeredText(font, message, width / 2, height - 40, msgColor);
        super.extractRenderState(g);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    static String join(String[] a) { return String.join(", ", Arrays.asList(a)); }
}
