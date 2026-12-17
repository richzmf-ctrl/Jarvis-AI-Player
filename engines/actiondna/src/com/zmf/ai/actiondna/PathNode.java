package com.zmf.ai.actiondna;

import java.util.List;

/** One step of a path: where the player's feet should be, how to get there, and blocks to break/place. */
public record PathNode(Pos pos, MoveType move, List<Pos> toBreak, Pos placeAt) {
    public PathNode(Pos pos, MoveType move) { this(pos, move, List.of(), null); }
}
