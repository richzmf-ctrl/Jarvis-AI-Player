package com.zmf.ai.actiondna;

/**
 * The only low-level actions the AI may perform. Each maps onto the game's normal player
 * input/interaction systems (key mappings, mining, using items, container clicks), so the
 * server sees ordinary player behaviour. Language-model output can never add new kinds.
 */
public enum ActionKind {
    LOOK_AT, MOVE_FORWARD, MOVE_BACK, STRAFE_LEFT, STRAFE_RIGHT, JUMP, SNEAK, SPRINT,
    ATTACK_ENTITY, BREAK_BLOCK, USE_ITEM, USE_ON_BLOCK, PLACE_BLOCK, SELECT_HOTBAR,
    CRAFT_RECIPE, CONTAINER_CLICK, CLOSE_CONTAINER, DROP_ITEM, RELEASE_ALL
}
