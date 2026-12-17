package com.zmf.ai.actiondna;

import java.util.List;

public record PathResult(List<PathNode> nodes, boolean complete, int expanded) {
    public boolean empty() { return nodes.size() <= 1; }
}
