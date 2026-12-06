package com.vipx.ultimate

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only handoff of the already-downloaded public Qwen3 model to ISLAM FREE AGENT.
 * The provider exposes exactly one file and only to the Islam app package.
 */
class QwenModelContentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (uri.path == MODEL_PATH) "application/octet-stream" else null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        enforceIslamCaller()
        if (uri.path != MODEL_PATH) throw FileNotFoundException("Unknown model URI")
        val model = verifiedCandidate()
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf(MODEL_NAME, model.length()))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        enforceIslamCaller()
        if (uri.path != MODEL_PATH || mode != "r") {
            throw FileNotFoundException("Only read access to the Qwen3 model is supported")
        }
        val model = verifiedCandidate()
        return ParcelFileDescriptor.open(model, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Read-only model provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only model provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Read-only model provider")

    private fun enforceIslamCaller() {
        val appContext = context ?: throw SecurityException("Provider context unavailable")
        val callerPackages = appContext.packageManager.getPackagesForUid(Binder.getCallingUid()).orEmpty()
        if (!callerPackages.contains(ALLOWED_CALLER)) {
            throw SecurityException("Only ISLAM FREE AGENT may read the local Qwen3 model")
        }
    }

    private fun verifiedCandidate(): File {
        val appContext = context ?: throw FileNotFoundException("VIP X context unavailable")
        val file = LocalLlmRuntime.modelFile(appContext)
        if (!file.isFile || file.length() != MODEL_BYTES) {
            throw FileNotFoundException("Qwen3 model is not downloaded in VIP X")
        }
        return file
    }

    companion object {
        private const val MODEL_PATH = "/qwen3"
        private const val MODEL_NAME = "Qwen3-0.6B.litertlm"
        private const val MODEL_BYTES = 613722264L
        private const val ALLOWED_CALLER = "com.islamfreeagent.app"
    }
}
