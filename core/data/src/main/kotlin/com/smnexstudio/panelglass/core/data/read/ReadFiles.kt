package com.smnexstudio.panelglass.core.data.read

import java.io.File
import java.util.UUID

/**
 * Where imported Read-tab PDFs live: `filesDir/read/<key>/document.pdf`, with an optional `cover.jpg` beside it.
 * Mirrors [com.smnexstudio.panelglass.core.data.studio.StudioFiles] so path checks and orphan cleanup behave identically.
 */
class ReadFiles(val root: File) {
    private val pending = java.util.Collections.synchronizedSet(HashSet<String>())

    fun newDocDir(): Pair<String, File> {
        val rel = "$DOCS/" + UUID.randomUUID().toString().replace("-", "")
        val dir = File(root, rel)
        dir.mkdirs()
        pending += rel
        return rel to dir
    }

    fun settle(rel: String) {
        pending.remove(rel)
    }

    /** Resolves a Read-relative path safely; anything outside [root] is refused. */
    fun file(rel: String): File {
        val f = File(root, rel).canonicalFile
        require(f.path.startsWith(root.canonicalFile.path + File.separator)) { "outside the Read root" }
        return f
    }

    fun deleteDocDir(relFileOrDir: String) {
        val rel = if (relFileOrDir.count { it == '/' } >= 2) relFileOrDir.substringBeforeLast('/') else relFileOrDir
        if (!rel.startsWith("$DOCS/")) return
        runCatching { file(rel).deleteRecursively() }
    }

    fun docBytes(relFileOrDir: String): Long {
        val rel = if (relFileOrDir.count { it == '/' } >= 2) relFileOrDir.substringBeforeLast('/') else relFileOrDir
        if (!rel.startsWith("$DOCS/")) return 0L
        return runCatching { file(rel).walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
    }

    fun totalBytes(): Long =
        runCatching { if (root.isDirectory) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L }.getOrDefault(0L)

    fun sweepOrphans(known: Set<String>): Int {
        val dirs = File(root, DOCS).listFiles() ?: return 0
        var removed = 0
        for (d in dirs) {
            val rel = "$DOCS/${d.name}"
            if (rel !in known && rel !in pending && d.deleteRecursively()) removed++
        }
        return removed
    }

    companion object {
        const val DOCS = "docs"
        const val DOCUMENT = "document.pdf"
        const val COVER = "cover.jpg"
    }
}
