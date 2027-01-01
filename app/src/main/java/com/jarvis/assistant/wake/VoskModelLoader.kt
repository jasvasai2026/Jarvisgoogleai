package com.jarvis.assistant.wake

import android.content.Context
import android.content.res.AssetManager
import org.vosk.Model
import java.io.File
import java.io.FileOutputStream

/**
 * Unpacks the bundled Vosk small-en-us model from assets/model-en-us to filesDir once
 * (guarded by a .unpacked_v1 marker) and loads the native Model instance.
 */
object VoskModelLoader {

    private const val ASSET_DIR = "model-en-us"
    private const val DEST_DIR_NAME = "vosk-model-en-us"
    private const val MARKER_FILE = ".unpacked_v1"

    @Volatile
    private var cachedModel: Model? = null

    @Synchronized
    fun loadModel(context: Context): Model? {
        cachedModel?.let { return it }

        val destDir = File(context.applicationContext.filesDir, DEST_DIR_NAME)
        val marker = File(destDir, MARKER_FILE)

        if (!marker.exists()) {
            destDir.deleteRecursively()
            val ok = copyAssetFolder(context.assets, ASSET_DIR, destDir)
            if (!ok) return null
            marker.createNewFile()
        }

        return try {
            val model = Model(destDir.absolutePath)
            cachedModel = model
            model
        } catch (_: Exception) {
            null
        }
    }

    private fun copyAssetFolder(assets: AssetManager, assetPath: String, destDir: File): Boolean {
        return try {
            val children = assets.list(assetPath)
            if (children.isNullOrEmpty()) {
                destDir.parentFile?.mkdirs()
                assets.open(assetPath).use { input ->
                    FileOutputStream(destDir).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    }
                }
            } else {
                if (!destDir.exists()) destDir.mkdirs()
                for (child in children) {
                    val childAsset = "$assetPath/$child"
                    val childDest = File(destDir, child)
                    if (!copyAssetFolder(assets, childAsset, childDest)) {
                        return false
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
