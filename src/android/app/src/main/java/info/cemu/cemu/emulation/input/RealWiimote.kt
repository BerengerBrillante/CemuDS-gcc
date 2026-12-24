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
    private var samples = 0
    private var last: Boolean? = null
    private var lastKnown: Boolean? = null

    fun onGyro(x: Float, y: Float, z: Float) = gyro.onSample(x, y, z)

    fun onAccel(x: Float, y: Float, z: Float) {
        accel.onSample(x, y, z)
        if (++samples % CHECK_EVERY != 0) return
        val isConnected = AutoControllerType.isRemoteConnected()
        val known = AutoControllerType.isRealRemote(isConnected, gyro.hasMoved, accel.hasMoved)
        if (known != null && known != lastKnown) {
            lastKnown = known
            Log.i("RealWiimote", "$padName: real remote $known")
            AutoControllerType.onControllerKnown(padDescriptor, padName, known)
        }

        val wiimotes = (0 until NativeInput.MAX_CONTROLLERS).filter {
            NativeInput.getControllerType(it) == NativeInput.EmulatedControllerType.WIIMOTE
        }
        val real = isReal(isConnected, gyro.hasMoved, wiimotes.size)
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
         */
        fun isReal(isRemoteConnected: Boolean, hasGyroMoved: Boolean, wiimotePlayers: Int) =
            isRemoteConnected && (!hasGyroMoved || wiimotePlayers == 1)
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
