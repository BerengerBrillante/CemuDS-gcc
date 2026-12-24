// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.view.InputDevice
import info.cemu.cemu.nativeinterface.NativeInput

/**
 * CemuDS-gcc: is the pad of a Wii Remote player a real Wii Remote? Gaming Control Center gives it
 * the same virtual pad as a phone or a gamepad, but its directions and motion are along its own
 * axes: turning them for "sideways", as for a phone, turned them twice.
 */
internal class RealWiimote(private val padName: String) {
    private val gyro = SteadyGyro()
    private var samples = 0
    private var last: Boolean? = null

    fun onGyro(x: Float, y: Float, z: Float) {
        gyro.onSample(x, y, z)
        if (samples++ % CHECK_EVERY != 0) return
        val types = (0 until NativeInput.MAX_CONTROLLERS).map { NativeInput.getControllerType(it) }
        val wiimotes = types.indices.filter { types[it] == NativeInput.EmulatedControllerType.WIIMOTE }
        val real = isReal(isRemoteConnected(), gyro.hasMoved, wiimotes.size)
        if (real == last) return
        last = real
        wiimotes.filter { player ->
            NativeInput.getControllerMappings(player).values.any { it.startsWith("$padName: ") }
        }.forEach { NativeInput.setRealWiimote(it, real) }
    }

    companion object {
        private const val CHECK_EVERY = 100
        private const val REMOTE_NAME = "Nintendo Wii Remote"

        private fun isRemoteConnected() =
            InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.name == REMOTE_NAME }

        /**
         * A Wii Remote without Motion Plus has no gyro: a pad whose gyro moves is a phone or a gamepad,
         * or a remote with Motion Plus, which is taken for granted when only one player has this type.
         */
        fun isReal(isRemoteConnected: Boolean, hasGyroMoved: Boolean, wiimotePlayers: Int) =
            isRemoteConnected && (!hasGyroMoved || wiimotePlayers == 1)
    }
}

/** Has this gyro ever given two different values? */
internal class SteadyGyro {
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
