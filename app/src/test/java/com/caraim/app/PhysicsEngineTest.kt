package com.caraim.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicsEngineTest {
    private val engine = PhysicsEngine()

    @Test fun equalMassHeadOnCollisionExchangesVelocity() {
        val config = PhysicsConfig(0.0, 0.0, 200.0, 100.0, restitution = 1.0,
            railRestitution = 1.0, rollingDeceleration = 0.0,
            fixedStepSeconds = 0.001, maxSeconds = 0.08)
        val result = engine.simulate(listOf(
            PhysicsCoin(1, Vec2(50.0, 50.0), Vec2(100.0, 0.0), 10.0),
            PhysicsCoin(2, Vec2(75.0, 50.0), Vec2(0.0, 0.0), 10.0)
        ), config)
        val a = result.last().coins.first { it.id == 1 }
        val b = result.last().coins.first { it.id == 2 }
        assertTrue("striker should lose most of its forward speed", a.velocity.x < 10.0)
        assertTrue("target should move forward", b.velocity.x > 80.0)
    }

    @Test fun railCollisionReversesNormalVelocity() {
        val config = PhysicsConfig(0.0, 0.0, 100.0, 100.0, restitution = 1.0,
            railRestitution = 1.0, rollingDeceleration = 0.0,
            fixedStepSeconds = 0.001, maxSeconds = 0.2)
        val result = engine.simulate(listOf(
            PhysicsCoin(1, Vec2(80.0, 50.0), Vec2(100.0, 0.0), 10.0)
        ), config)
        assertTrue("coin should rebound from right rail", result.last().coins.single().velocity.x < 0.0)
    }

    @Test fun pocketCaptureStopsCoin() {
        val config = PhysicsConfig(0.0, 0.0, 200.0, 200.0, rollingDeceleration = 0.0,
            pocketRadius = 12.0, fixedStepSeconds = 0.001, maxSeconds = 0.2)
        val result = engine.simulate(listOf(
            PhysicsCoin(1, Vec2(30.0, 30.0), Vec2(-30.0, -30.0), 5.0)
        ), config, listOf(Vec2(20.0, 20.0)))
        val coin = result.last().coins.single()
        assertTrue("coin should be pocketed", coin.pocketed)
        assertEquals(0.0, coin.velocity.length(), 0.0)
    }

    @Test fun frictionEventuallyStopsCoin() {
        val config = PhysicsConfig(0.0, 0.0, 500.0, 500.0, rollingDeceleration = 100.0,
            fixedStepSeconds = 0.01, maxSeconds = 2.0)
        val result = engine.simulate(listOf(
            PhysicsCoin(1, Vec2(100.0, 100.0), Vec2(50.0, 0.0), 5.0)
        ), config)
        assertEquals(0.0, result.last().coins.single().velocity.length(), 0.0)
    }
}
