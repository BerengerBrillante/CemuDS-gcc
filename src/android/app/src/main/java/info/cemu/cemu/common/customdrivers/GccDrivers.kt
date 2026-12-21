// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.customdrivers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File

/** Gaming Control Center keeps GPU drivers in GamingControlCenter/DRIVERs/<chip> (CemuDS-gcc). */
object GccDrivers {
    const val FOLDER = "GamingControlCenter/DRIVERs"

    fun isAvailable(context: Context): Boolean {
        val installed = try {
            context.packageManager.getPackageInfo("com.gamingcontrolcenter", 0); true
        } catch (_: Exception) {
            false
        }
        return installed || File("/sdcard/$FOLDER").isDirectory
    }

    val folderUri: Uri
        get() = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$FOLDER")

    /** The file picker, opened straight in GCC's DRIVERs folder. */
    class OpenDriverInGcc : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folderUri)
    }
}
