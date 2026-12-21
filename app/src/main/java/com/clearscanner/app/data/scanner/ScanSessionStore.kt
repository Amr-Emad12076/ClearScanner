package com.clearscanner.app.data.scanner

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Disk-backed workspace under cacheDir/session/ so multi-page scan sessions
 * never hold Bitmap lists in memory (zero OOM risk on 10+ page documents).
 */
class ScanSessionStore(context: Context) {
    private val sessionRoot = File(context.cacheDir, SESSION_DIR_NAME)

    fun newSessionDir(): File {
        val dir = File(sessionRoot, UUID.randomUUID().toString())
        dir.mkdirs()
        return dir
    }

    fun newTempCaptureFile(sessionDir: File): File {
        if (!sessionDir.exists()) sessionDir.mkdirs()
        return File(sessionDir, "raw_${UUID.randomUUID()}.jpg")
    }

    fun clearSessionDir(sessionDir: File?) {
        if (sessionDir != null && sessionDir.exists()) {
            sessionDir.deleteRecursively()
        }
    }

    fun clearAllSessions() {
        if (sessionRoot.exists()) {
            sessionRoot.deleteRecursively()
        }
    }

    private companion object {
        const val SESSION_DIR_NAME = "session"
    }
}
