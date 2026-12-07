import Foundation

/// Converts a block path into per-tick (20 Hz) player positions, applying simple gravity and
/// step-up physics, so the server receives plausible walking movement.
final class MovementController {
    private(set) var path: [BlockPos] = []
    private var index = 0
    var walkSpeed: Double = 0.215     // blocks/tick (vanilla walking ≈ 4.3 m/s)
    var sprintSpeed: Double = 0.28
    var sprinting = false
    private var verticalVelocity: Double = 0
    private(set) var stuckTicks = 0
    private var lastProgressPosition = Vec3.zero

    var isMoving: Bool { index < path.count }
    var remainingWaypoints: Int { max(0, path.count - index) }
    var destination: BlockPos? { path.last }

    func setPath(_ p: [BlockPos]) {
        path = p
        index = p.count > 1 ? 1 : p.count
        stuckTicks = 0
    }

    func stop() {
        path = []
        index = 0
    }

    /// Advances one tick. Returns the new position, yaw, and whether the player is on the ground.
    func tick(position: Vec3, world: WorldState) -> (Vec3, Float?, Bool) {
        var pos = position
        var yaw: Float?
        let feet = pos.blockPos
        let groundBelow = world.isSolid(BlockPos(x: feet.x, y: Int(floor(pos.y - 0.001)), z: feet.z))
        let inWater = world.isWater(feet)

        if index < path.count {
            let target = path[index]
            let tx = Double(target.x) + 0.5, tz = Double(target.z) + 0.5, ty = Double(target.y)
            let dx = tx - pos.x, dz = tz - pos.z
            let dist = (dx * dx + dz * dz).squareRoot()
            let speed = (sprinting ? sprintSpeed : walkSpeed) * (inWater ? 0.45 : 1.0)
            if dist > 0.01 {
                let step = min(speed, dist)
                pos.x += dx / dist * step
                pos.z += dz / dist * step
                yaw = Float(atan2(-dx, dz) * 180 / .pi)
            }
            // Vertical: climb toward a higher waypoint, fall toward a lower one.
            if ty > pos.y + 0.01 {
                pos.y = min(ty, pos.y + (inWater ? 0.12 : 0.42))
                verticalVelocity = 0
            } else if ty < pos.y - 0.01 {
                verticalVelocity = min(verticalVelocity + 0.08, 0.6)
                pos.y = max(ty, pos.y - verticalVelocity)
            } else {
                verticalVelocity = 0
            }
            if dist <= 0.12 && abs(ty - pos.y) < 0.05 {
                pos.x = tx; pos.z = tz; pos.y = ty
                index += 1
            }
            if pos.distance(to: lastProgressPosition) < 0.02 { stuckTicks += 1 } else { stuckTicks = 0 }
            lastProgressPosition = pos
        } else if !groundBelow && !inWater {
            // Free fall when idle above air (e.g. block mined beneath us).
            verticalVelocity = min(verticalVelocity + 0.08, 3.0)
            var newY = pos.y - verticalVelocity
            let landing = Int(floor(newY))
            if world.isSolid(BlockPos(x: feet.x, y: landing, z: feet.z)) {
                newY = Double(landing + 1)
                verticalVelocity = 0
            }
            pos.y = newY
        } else {
            verticalVelocity = 0
        }
        let below = BlockPos(x: Int(floor(pos.x)), y: Int(floor(pos.y - 0.001)), z: Int(floor(pos.z)))
        let onGround = (pos.y - floor(pos.y)) < 0.001 && world.isSolid(below)
        return (pos, yaw, onGround)
    }
}
