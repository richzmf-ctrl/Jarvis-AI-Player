import Foundation

/// A* pathfinding over the decoded block world (walk, diagonal walk, 1-block step up, drops up to 3, swimming).
struct Pathfinder {
    let world: WorldState
    var maxNodes = 6000
    var maxDrop = 3

    struct Result {
        let path: [BlockPos]
        let reachedGoal: Bool
        let expanded: Int
    }

    private struct Node: Comparable {
        let pos: BlockPos
        let f: Double
        static func < (a: Node, b: Node) -> Bool { a.f < b.f }
    }

    /// Finds a path from `start` toward `goal`. If the goal is unreachable within the node budget,
    /// returns the path to the closest explored position (partial path), like a real player would.
    func findPath(from start: BlockPos, to goal: BlockPos, tolerance: Double = 1.5) -> Result {
        var open = BinaryHeap<Node>()
        var gScore: [BlockPos: Double] = [start: 0]
        var cameFrom: [BlockPos: BlockPos] = [:]
        var closed = Set<BlockPos>()
        open.push(Node(pos: start, f: heuristic(start, goal)))
        var best = start
        var bestH = heuristic(start, goal)
        var expanded = 0

        while let current = open.pop() {
            if closed.contains(current.pos) { continue }
            closed.insert(current.pos)
            expanded += 1
            let h = heuristic(current.pos, goal)
            if h < bestH { bestH = h; best = current.pos }
            if h <= tolerance {
                return Result(path: reconstruct(cameFrom, current.pos), reachedGoal: true, expanded: expanded)
            }
            if expanded >= maxNodes { break }
            let g = gScore[current.pos] ?? .infinity
            for (next, cost) in neighbors(of: current.pos) where !closed.contains(next) {
                let tentative = g + cost
                if tentative < (gScore[next] ?? .infinity) {
                    gScore[next] = tentative
                    cameFrom[next] = current.pos
                    open.push(Node(pos: next, f: tentative + heuristic(next, goal)))
                }
            }
        }
        return Result(path: reconstruct(cameFrom, best), reachedGoal: false, expanded: expanded)
    }

    private func heuristic(_ a: BlockPos, _ b: BlockPos) -> Double {
        let dx = Double(a.x - b.x), dy = Double(a.y - b.y), dz = Double(a.z - b.z)
        return (dx * dx + dy * dy + dz * dz).squareRoot()
    }

    private func reconstruct(_ cameFrom: [BlockPos: BlockPos], _ end: BlockPos) -> [BlockPos] {
        var path = [end]
        var cur = end
        while let prev = cameFrom[cur] {
            path.append(prev)
            cur = prev
        }
        return Array(path.reversed())
    }

    private static let cardinal = [(1, 0), (-1, 0), (0, 1), (0, -1)]
    private static let diagonal = [(1, 1), (1, -1), (-1, 1), (-1, -1)]

    func neighbors(of p: BlockPos) -> [(BlockPos, Double)] {
        var out: [(BlockPos, Double)] = []
        let inWater = world.isWater(p)
        for (dx, dz) in Pathfinder.cardinal {
            let side = p.offset(dx, 0, dz)
            if world.isStandable(side) {
                out.append((side, inWater ? 2.0 : 1.0))
                continue
            }
            // Step up one block (jump): needs head room above current position.
            let up = p.offset(dx, 1, dz)
            if world.isStandable(up) && world.isPassable(p.offset(0, 2, 0)) {
                out.append((up, 2.2))
                continue
            }
            // Drop down: the column in front must be clear.
            if world.isPassable(side) && world.isPassable(side.offset(0, 1, 0)) {
                for k in 1...maxDrop {
                    let down = side.offset(0, -k, 0)
                    if world.isStandable(down) {
                        out.append((down, 1.0 + Double(k) * 0.6))
                        break
                    }
                    if !world.isPassable(down) { break }
                }
            }
        }
        for (dx, dz) in Pathfinder.diagonal {
            let d = p.offset(dx, 0, dz)
            guard world.isStandable(d),
                  world.isPassable(p.offset(dx, 0, 0)), world.isPassable(p.offset(dx, 1, 0)),
                  world.isPassable(p.offset(0, 0, dz)), world.isPassable(p.offset(0, 1, dz)) else { continue }
            out.append((d, 1.45))
        }
        if inWater {
            let up = p.offset(0, 1, 0)
            if world.isWater(up) || world.isStandable(up) { out.append((up, 1.5)) }
        }
        return out
    }

    /// A random reachable standable spot roughly `radius` blocks away — used for exploration.
    func randomDestination(around p: BlockPos, radius: Int, attempts: Int = 40) -> BlockPos? {
        for _ in 0..<attempts {
            let angle = Double.random(in: 0..<(2 * .pi))
            let r = Double(radius) * Double.random(in: 0.5...1.0)
            let x = p.x + Int(cos(angle) * r), z = p.z + Int(sin(angle) * r)
            guard world.isLoaded(blockX: x, blockZ: z) else { continue }
            for dy in stride(from: 8, through: -8, by: -1) {
                let c = BlockPos(x: x, y: p.y + dy, z: z)
                if world.isStandable(c) { return c }
            }
        }
        return nil
    }

    /// The nearest standable position adjacent to a block (to mine or interact with it).
    func standingSpot(near target: BlockPos, from start: BlockPos) -> BlockPos? {
        var candidates: [BlockPos] = []
        for (dx, dz) in Pathfinder.cardinal {
            for dy in -1...1 {
                let c = target.offset(dx, dy, dz)
                if world.isStandable(c) { candidates.append(c) }
            }
        }
        let above = target.offset(0, 1, 0)
        if world.isStandable(above) { candidates.append(above) }
        return candidates.min { $0.distanceSquared(to: start) < $1.distanceSquared(to: start) }
    }
}

struct BinaryHeap<T: Comparable> {
    private var items: [T] = []
    var isEmpty: Bool { items.isEmpty }
    var count: Int { items.count }

    mutating func push(_ v: T) {
        items.append(v)
        var i = items.count - 1
        while i > 0 {
            let parent = (i - 1) / 2
            if items[i] < items[parent] { items.swapAt(i, parent); i = parent } else { break }
        }
    }

    mutating func pop() -> T? {
        guard !items.isEmpty else { return nil }
        items.swapAt(0, items.count - 1)
        let v = items.removeLast()
        var i = 0
        while true {
            let l = 2 * i + 1, r = l + 1
            var m = i
            if l < items.count && items[l] < items[m] { m = l }
            if r < items.count && items[r] < items[m] { m = r }
            if m == i { break }
            items.swapAt(i, m)
            i = m
        }
        return v
    }
}
