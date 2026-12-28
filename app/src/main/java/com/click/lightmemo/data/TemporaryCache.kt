package com.click.lightmemo.data

import java.io.File
import java.util.concurrent.TimeUnit

object TemporaryCache {
    private val retention = TimeUnit.DAYS.toMillis(7)

    private fun files(root: File): List<File> = buildList {
        add(File(root, "recognition-results.json"))
        for (name in listOf("camera", "target-plan")) {
            val dir = File(root, name)
            if (dir.exists()) addAll(dir.listFiles() ?: throw java.io.IOException("Cannot list $name"))
        }
    }.filter { it.isFile }

    @Synchronized
    fun size(root: File) = files(root).sumOf { it.length() }

    @Synchronized
    fun clear(root: File, expiredOnly: Boolean = false, now: Long = System.currentTimeMillis()): Long {
        var freed = 0L
        for (file in files(root)) {
            if (expiredOnly && file.lastModified() > now - retention) continue
            val bytes = file.length()
            if (file.delete()) freed += bytes
        }
        return freed
    }
}
