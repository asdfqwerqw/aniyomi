package eu.kanade.tachiyomi.data.cache

import android.content.Context
import java.io.File
import java.io.InputStream

class ReadListCoverCache(
    private val context: Context,
) {
    private val cacheDir: File by lazy {
        File(context.filesDir, "readlist_covers").apply { mkdirs() }
    }

    fun getCustomCoverFile(readListId: Long): File? {
        val file = File(cacheDir, "$readListId.jpg")
        return file.takeIf { it.exists() && it.length() > 0 }
    }

    fun setCustomCover(readListId: Long, inputStream: InputStream): String {
        val target = File(cacheDir, "$readListId.jpg")
        target.outputStream().use { out ->
            inputStream.copyTo(out)
        }
        return target.absolutePath
    }

    fun deleteCustomCover(readListId: Long): Boolean {
        val target = File(cacheDir, "$readListId.jpg")
        return if (target.exists()) target.delete() else false
    }
}
