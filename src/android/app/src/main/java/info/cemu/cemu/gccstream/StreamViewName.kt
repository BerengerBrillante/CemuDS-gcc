// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import androidx.compose.runtime.Composable
import info.cemu.cemu.common.ui.localization.tr

@Composable
fun streamViewToString(view: StreamView): String = when (view) {
    StreamView.FULL -> tr("Full screen")
    StreamView.TOP_LEFT -> tr("Top left")
    StreamView.TOP_RIGHT -> tr("Top right")
    StreamView.BOTTOM_LEFT -> tr("Bottom left")
    StreamView.BOTTOM_RIGHT -> tr("Bottom right")
    StreamView.TOP -> tr("Top half")
    StreamView.BOTTOM -> tr("Bottom half")
    StreamView.LEFT -> tr("Left half")
    StreamView.RIGHT -> tr("Right half")
}
