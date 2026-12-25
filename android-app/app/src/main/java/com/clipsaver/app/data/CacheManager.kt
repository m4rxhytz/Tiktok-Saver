package com.clipsaver.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object CacheManager {
    private val TEMP_DIRS = listOf("clipsaver_info", "clipsaver_dl", "clipsaver_slideshow", "image_cache")

    suspend fun calculateCacheBytes(context: Context): Long = withContext(Dispatchers.IO) {
        TEMP_DIRS.sumOf { name -> folderSize(File(context.cacheDir, name)) }
    }

    suspend fun clearTempCache(context: Context): Long = withContext(Dispatchers.IO) {
        val before = calculateCacheBytes(context)
        TEMP_DIRS.forEach { name ->
            val dir = File(context.cacheDir, name)
            if (dir.exists()) {
                runCatching { dir.deleteRecursively() }
            }
        }
        val after = calculateCacheBytes(context)
        (before - after).coerceAtLeast(0L)
    }

    private fun folderSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { folderSize(it) } ?: 0L
    }
}
