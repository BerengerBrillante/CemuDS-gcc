// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.util.Log
import info.cemu.cemu.common.input.AutoControllerType
import info.cemu.cemu.nativeinterface.NativeInput

/**
 * CemuDS-gcc: is the pad of a Wii Remote player a real Wii Remote? Gaming Control Center gives it
 * the same virtual pad as a phone or a gamepad, but its directions and motion are along its own
 * axes: turning them for "sideways", as for a phone, turned them twice.
 */
internal class RealWiimote(private val padDescriptor: String, private val padName: String) {
    private val gyro = SteadySensor()
    private val accel = SteadySensor()
    private val tilt = TiltWithoutGyro()
    private var samples = 0
    private var last: Boolean? = null

    val isTiltedWithoutGyro get() = tilt.isSeen
    private var lastKnown: Boolean? = null

    fun onGyro(x: Float, y: Float, z: Float) {
        gyro.onSample(x, y, z)
        tilt.onGyro(x, y, z)
    }

    fun onAccel(x: Float, y: Float, z: Float) {
        accel.onSample(x, y, z)
        tilt.onAccel(x, y, z)
        if (++samples % CHECK_EVERY != 0) return
        val isConnected = AutoControllerType.isRemoteConnected()
        val known = AutoControllerType.isRealRemote(isConnected, gyro.hasMoved, accel.hasMoved, tilt.isSeen)
        if (known != null && known != lastKnown) {
            lastKnown = known
            Log.i("RealWiimote", "$padName: real remote $known")
            AutoControllerType.onControllerKnown(padDescriptor, padName, known)
        }

        val wiimotes = (0 until NativeInput.MAX_CONTROLLERS).filter {
            NativeInput.getControllerType(it) == NativeInput.EmulatedControllerType.WIIMOTE
        }
        val real = isReal(isConnected, gyro.hasMoved, wiimotes.size, tilt.isSeen) ?: return
        if (real == last) return
        last = real
        wiimotes.filter { player ->
            NativeInput.getControllerMappings(player).values.any { it.startsWith("$padName: ") }
        }.forEach { NativeInput.setRealWiimote(it, real) }
    }

    companion object {
        private const val CHECK_EVERY = 100

        /**
         * A Wii Remote without Motion Plus has no gyro: a pad whose gyro moves is a phone or a gamepad,
         * or a remote with Motion Plus, which is taken for granted when only one player has this type.
         * Gaming Control Center may hide the remote from Android: tilting without any gyro is enough.
         * Null: nothing sure yet.
         */
        fun isReal(
            isRemoteConnected: Boolean, hasGyroMoved: Boolean, wiimotePlayers: Int, hasTiltedWithoutGyro: Boolean,
        ): Boolean? = when {
            hasTiltedWithoutGyro -> true
            hasGyroMoved -> isRemoteConnected && wiimotePlayers == 1
            isRemoteConnected -> true
            else -> null
        }
    }
}

/** Was the controller clearly tilted while its gyro said nothing? A phone or a gamepad cannot do that. */
internal class TiltWithoutGyro {
    private var lastGyro: Triple<Float, Float, Float>? = null
    private var reference: Triple<Float, Float, Float>? = null
    private var samples = 0
    var isSeen = false
        private set

    fun onGyro(x: Float, y: Float, z: Float) {
        val sample = Triple(x, y, z)
        val hasTurned = lastGyro != null && lastGyro != sample
        lastGyro = sample
        if (!hasTurned) return
        reference = null
        isSeen = false
    }

    fun onAccel(x: Float, y: Float, z: Float) {
        if (isSeen) return
        val from = reference
        // A new start now and then: a gyro may hide a very slow turn.
        if (from == null || ++samples >= WINDOW) {
            reference = Triple(x, y, z)
            samples = 0
            return
        }
        val dx = x - from.first
        val dy = y - from.second
        val dz = z - from.third
        isSeen = dx * dx + dy * dy + dz * dz > MIN_TILT * MIN_TILT
    }

    private companion object {
        const val WINDOW = 100
        const val MIN_TILT = 3f // m/s2, about 18 degrees
    }
}

/** Has this sensor ever given two different values? */
internal class SteadySensor {
    private var first: Triple<Float, Float, Float>? = null
    var hasMoved = false
        private set

    fun onSample(x: Float, y: Float, z: Float) {
        if (hasMoved) return
        val sample = Triple(x, y, z)
        val reference = first
        if (reference == null) first = sample else hasMoved = reference != sample
    }
}
