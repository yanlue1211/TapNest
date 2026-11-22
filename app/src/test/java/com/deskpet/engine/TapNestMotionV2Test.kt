package com.deskpet.engine

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class TapNestMotionV2Test {
    private val ear = TapNestLayer(id = "ear_left", image = "ear.png",
        interactionConfigured = true, tapShake = true,
        bones = listOf(TapNestBonePoint(.5f, .9f), TapNestBonePoint(.5f, .65f),
            TapNestBonePoint(.5f, .4f), TapNestBonePoint(.5f, .1f)),
        tapFlexible = TapNestImpulse(enabled = true))

    @Test fun tipImpulseWorksWithIdleDisabledAndKeepsRootSegmentStill() {
        val angles = TapNestLayerActions.jointAngles(ear, listOf(ear), 100L, 100L, null)!!
        assertEquals(0f, angles[0], .0001f)
        assertTrue(abs(angles.sum()) > .01f)
        assertNotNull(TapNestFlexibleMesh.vertices(ear, 512, 512, 100L, jointAngles = angles))
    }

    @Test fun touchOverridesTimedPulseWithoutAccumulationAndReturnsToIdle() {
        val layer = ear.copy(periodicEnabled = true, periodicIntervalSeconds = 2f,
            periodicFlexible = TapNestImpulse(enabled = true, amplitude = 50f))
        val idle = floatArrayOf(2f, 1f, -1f)
        val tapped = TapNestLayerActions.jointAngles(layer, listOf(layer), 2100L, 100L, idle)!!
        val onlyTap = TapNestLayerActions.jointAngles(ear, listOf(ear), 2100L, 100L, idle)!!
        assertArrayEquals(onlyTap, tapped, .0001f)
        repeat(100) {
            assertArrayEquals(tapped, TapNestLayerActions.jointAngles(layer, listOf(layer), 2100L, 100L, idle), .0001f)
        }
        assertSame(idle, TapNestLayerActions.jointAngles(ear, listOf(ear), 3000L, 680L, idle))
    }

    @Test fun savedNamesAndIndependentActionsRoundTripWithoutChangingBindings() {
        val rig = TapNestRig(canvasWidth = 512, canvasHeight = 512, layers = listOf(
            ear.copy(periodicFlexible = TapNestImpulse(enabled = true, amplitude = 5f)),
            TapNestLayer(id = "ear_left_f1", image = "unchanged.png", frameOwner = ear.id,
                frameIndex = 1, displayName = "开心眯眼🐶")))
        val decoded = Json.decodeFromString(TapNestRig.serializer(), Json.encodeToString(TapNestRig.serializer(), rig))
        assertEquals(rig, decoded)
        assertEquals("开心眯眼🐶", TapNestLayerActions.frameLabel(decoded.layers[0], decoded.layers, 1))
        assertEquals(18f, decoded.layers[0].tapFlexible.amplitude, .001f)
        assertEquals(5f, decoded.layers[0].periodicFlexible.amplitude, .001f)
        val old = Json.decodeFromString(TapNestLayer.serializer(), """{"id":"tail","image":"tail.png"}""")
        assertFalse(old.tapFlexible.enabled)
        assertFalse(old.periodicFlexible.enabled)
    }

    @Test fun hatReservationDoesNotChangeAuthoredCanvasOrMotion() {
        val hat = TapNestLayer("hat", "hat.png", interactionConfigured = true,
            tapShake = true, tapMotion = TapNestPartMotion.HAT_POP, hatFlightHeight = .4f)
        val rig = TapNestRig(canvasWidth = 512, canvasHeight = 512, layers = listOf(hat))
        assertTrue(TapNestLayerActions.flightTopInset(rig) >= 205)
        assertEquals(512, rig.canvasHeight)
        assertEquals(-204.8f, TapNestLayerActions.motionPose(hat, 345L).y, .01f)
        assertEquals(0, TapNestLayerActions.flightTopInset(rig.copy(layers = listOf(hat.copy(tapShake = false)))))
    }

    @Test fun sharedBoneTapDoesNotResetContinuousSpringOrChangeItsRange() {
        val commonBones = listOf(
            TapNestBonePoint(.5f, .95f), TapNestBonePoint(.55f, .65f),
            TapNestBonePoint(.60f, .35f), TapNestBonePoint(.68f, .10f))
        val idleRange = TapNestMotionPlane(enabled = true, negativeLimit = 0f, positiveLimit = 18f)
        val layer = ear.copy(
            bones = commonBones, idleBones = commonBones.toList(), tapBones = commonBones.toList(),
            idleSwing = true, idleFlexibleEnabled = true, swingMode = TapNestSwingMode.SPRING,
            springVersion = 2, shapePreservation = .8f, idlePlane = idleRange,
            tapPlane = TapNestMotionPlane(enabled = false),
            tapFlexible = TapNestImpulse(enabled = true, amplitude = 32f, durationMs = 680L))
        assertTrue(TapNestLayerActions.hasSharedContinuousFlexibleAction(layer))
        val control = TapNestSpringChain()
        val animated = TapNestSpringChain()
        for (time in 0L..462L step 33L) {
            control.step(layer, time)
            animated.step(TapNestLayerActions.skinForAction(layer, listOf(layer), time, -10000L), time)
        }
        // The independent tap plane must NOT replace the continuous spring's range.
        for (time in 495L..1188L step 33L) {
            val touchAge = time - 495L
            val skinned = TapNestLayerActions.skinForAction(layer, listOf(layer), time, touchAge)
            assertEquals(idleRange, skinned.idlePlane)
            assertEquals(commonBones, skinned.bones)
            assertArrayEquals(control.step(layer, time), animated.step(skinned, time), .0001f)
            val impulseActive = touchAge in 0 until TapNestLayerActions.tapMotionDuration(layer)
            val drive = TapNestLayerActions.meshAngleDriveAmplitude(
                skinned, listOf(layer), time, touchAge, impulseActive)
            assertEquals(0f, drive, .0001f)
        }
    }

    @Test fun sharedBoneFlickIsAdditiveAndReturnsSmoothlyToMovingIdlePose() {
        val bones = ear.bones
        val moving = ear.copy(idleSwing = true, idleFlexibleEnabled = true,
            tapBones = bones.toList(), idleBones = bones.toList(),
            tapFlexible = TapNestImpulse(enabled = true, amplitude = 32f,
                speed = 5f, count = 2, durationMs = 680L))
        val idle = floatArrayOf(2f, 3f, -1f)
        val atStart = TapNestLayerActions.jointAngles(moving, listOf(moving), 0L, 0L, idle)!!
        val beforeTap = TapNestLayerActions.jointAngles(moving, listOf(moving), 0L, -10000L, idle)!!
        val duringTap = TapNestLayerActions.jointAngles(moving, listOf(moving), 300L, 300L, idle)!!
        val atEnd = TapNestLayerActions.jointAngles(moving, listOf(moving), 680L, 680L, idle)!!
        assertArrayEquals(beforeTap, atStart, .0001f)
        assertArrayEquals(beforeTap, atEnd, .0001f)
        assertTrue(duringTap.zip(idle.toList()).any { (a, b) -> abs(a - b) > 1f })
    }

    @Test fun changingUnrelatedSettingsDoesNotResetSpringHistory() {
        val layer = ear.copy(idleSwing = true, swingMode = TapNestSwingMode.SPRING)
        val a = TapNestSpringChain(); val b = TapNestSpringChain()
        for (t in 0L..330L step 33L) { a.step(layer, t); b.step(layer, t) }
        assertArrayEquals(a.step(layer, 363L), b.step(layer.copy(displayName = "新名字", x = 10f), 363L), .0001f)
    }
}
