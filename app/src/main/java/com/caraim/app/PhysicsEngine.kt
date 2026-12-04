package com.caraim.app

import kotlin.math.hypot
import kotlin.math.sqrt

data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun length() = hypot(x, y)
    fun normalized(): Vec2 {
        val n = length()
        return if (n < 1e-9) Vec2(0.0, 0.0) else this * (1.0 / n)
    }
}

data class PhysicsCoin(
    val id: Int,
    var position: Vec2,
    var velocity: Vec2,
    val radius: Double,
    val mass: Double = 1.0,
    var pocketed: Boolean = false
)

data class PhysicsFrame(val timeSeconds: Double, val coins: List<PhysicsCoin>)

data class PhysicsConfig(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val restitution: Double = 0.88,
    val railRestitution: Double = 0.82,
    val rollingDeceleration: Double = 420.0,
    val pocketRadius: Double = 24.0,
    val fixedStepSeconds: Double = 1.0 / 240.0,
    val maxSeconds: Double = 4.0
) {
    init {
        require(right > left && bottom > top)
        require(restitution in 0.0..1.0 && railRestitution in 0.0..1.0)
        require(rollingDeceleration >= 0.0 && fixedStepSeconds > 0.0 && maxSeconds > 0.0)
    }
}

class PhysicsEngine {
    /**
     * Deterministic 2-D equal-plane rigid-disc simulation with friction,
     * disc-disc impulses, rail restitution and corner-pocket capture.
     * Coordinates are in one consistent board-space unit.
     */
    fun simulate(
        initial: List<PhysicsCoin>,
        config: PhysicsConfig,
        pockets: List<Vec2> = emptyList()
    ): List<PhysicsFrame> {
        require(initial.all { it.radius > 0.0 && it.mass > 0.0 })
        val coins = initial.map { it.copy() }.toMutableList()
        val frames = ArrayList<PhysicsFrame>()
        var time = 0.0
        frames.add(snapshot(time, coins))
        val steps = (config.maxSeconds / config.fixedStepSeconds).toInt().coerceAtMost(20000)

        repeat(steps) {
            val dt = config.fixedStepSeconds
            coins.filterNot { it.pocketed }.forEach { coin ->
                val speed = coin.velocity.length()
                if (speed > 0.0) {
                    val newSpeed = (speed - config.rollingDeceleration * dt).coerceAtLeast(0.0)
                    coin.velocity = if (newSpeed == 0.0) Vec2(0.0, 0.0) else coin.velocity * (newSpeed / speed)
                }
                coin.position = coin.position + coin.velocity * dt
                resolveRails(coin, config)
            }

            for (i in coins.indices) for (j in i + 1 until coins.size) {
                val a = coins[i]
                val b = coins[j]
                if (a.pocketed || b.pocketed) continue
                resolvePair(a, b, config.restitution)
            }

            if (pockets.isNotEmpty()) {
                coins.filterNot { it.pocketed }.forEach { coin ->
                    if (pockets.any { (it - coin.position).length() <= config.pocketRadius }) {
                        coin.pocketed = true
                        coin.velocity = Vec2(0.0, 0.0)
                    }
                }
            }

            time += dt
            if (it % 4 == 3) frames.add(snapshot(time, coins))
            if (coins.all { it.pocketed || it.velocity.length() < 0.5 }) return frames
        }
        frames.add(snapshot(time, coins))
        return frames
    }

    private fun resolveRails(c: PhysicsCoin, cfg: PhysicsConfig) {
        val minX = cfg.left + c.radius
        val maxX = cfg.right - c.radius
        val minY = cfg.top + c.radius
        val maxY = cfg.bottom - c.radius
        if (c.position.x < minX) {
            c.position = Vec2(minX, c.position.y)
            if (c.velocity.x < 0) c.velocity = Vec2(-c.velocity.x * cfg.railRestitution, c.velocity.y)
        } else if (c.position.x > maxX) {
            c.position = Vec2(maxX, c.position.y)
            if (c.velocity.x > 0) c.velocity = Vec2(-c.velocity.x * cfg.railRestitution, c.velocity.y)
        }
        if (c.position.y < minY) {
            c.position = Vec2(c.position.x, minY)
            if (c.velocity.y < 0) c.velocity = Vec2(c.velocity.x, -c.velocity.y * cfg.railRestitution)
        } else if (c.position.y > maxY) {
            c.position = Vec2(c.position.x, maxY)
            if (c.velocity.y > 0) c.velocity = Vec2(c.velocity.x, -c.velocity.y * cfg.railRestitution)
        }
    }

    private fun resolvePair(a: PhysicsCoin, b: PhysicsCoin, restitution: Double) {
        val delta = b.position - a.position
        val distance = delta.length()
        val minDistance = a.radius + b.radius
        if (distance >= minDistance) return
        val normal = if (distance < 1e-9) Vec2(1.0, 0.0) else delta * (1.0 / distance)
        val overlap = minDistance - distance
        val totalMass = a.mass + b.mass
        a.position = a.position - normal * (overlap * b.mass / totalMass)
        b.position = b.position + normal * (overlap * a.mass / totalMass)

        val relativeVelocity = b.velocity - a.velocity
        val alongNormal = relativeVelocity.dot(normal)
        if (alongNormal >= 0.0) return
        val impulseMagnitude = -(1.0 + restitution) * alongNormal / (1.0 / a.mass + 1.0 / b.mass)
        val impulse = normal * impulseMagnitude
        a.velocity = a.velocity - impulse * (1.0 / a.mass)
        b.velocity = b.velocity + impulse * (1.0 / b.mass)
    }

    private fun snapshot(time: Double, coins: List<PhysicsCoin>) =
        PhysicsFrame(time, coins.map { it.copy() })
}
