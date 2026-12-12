package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Disk cache for translated pages: the rendered page (overlay baked in) plus the blocks, so a
 * page he already read opens translated with no network at all. Lives in filesDir, not cacheDir,
 * because the system may wipe cacheDir under storage pressure.
 */
class TranslateCache(context: Context) {

    private val root = File(context.applicationContext.filesDir, "manga-translate")

    /** Translations of downloaded chapters live here and are never evicted. */
    private val pinnedRoot = File(root, "pinned")

    init {
        // A layout change in the renderer makes every stored page stale: drop them once per version.
        val marker = File(root, ".version")
        val stored = runCatching { marker.readText().trim().toInt() }.getOrNull()
        if (stored != VERSION) {
            root.deleteRecursively()
            root.mkdirs()
            runCatching { marker.writeText(VERSION.toString()) }
        }
    }

    fun key(pageId: Long, overlay: Boolean, engine: String): String {
        val raw = "$VERSION|$pageId|${TranslateSettings.SOURCE_LANGUAGE}|${TranslateSettings.TARGET_LANGUAGE}|$overlay|$engine"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun read(key: String): Pair<List<TranslateBlock>, Uri>? =
        readFrom(root, key) ?: readFrom(pinnedRoot, key)

    private fun readFrom(dir: File, key: String): Pair<List<TranslateBlock>, Uri>? {
        val json = File(dir, "$key.json")
        val jpg = File(dir, "$key.jpg")
        if (!json.isFile || !jpg.isFile) return null
        return try {
            val blocks = decode(json.readText())
            val now = System.currentTimeMillis()
            json.setLastModified(now)
            jpg.setLastModified(now)
            blocks to Uri.fromFile(jpg)
        } catch (e: Exception) {
            json.delete()
            jpg.delete()
            null
        }
    }

    fun write(key: String, blocks: List<TranslateBlock>, bitmap: Bitmap, pinned: Boolean = false): Uri {
        val dir = if (pinned) pinnedRoot else root
        dir.mkdirs()
        val jpg = File(dir, "$key.jpg")
        val json = File(dir, "$key.json")
        val jpgPart = File(dir, "$key.jpg.part")
        FileOutputStream(jpgPart).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out) }
        jpgPart.renameTo(jpg)
        val jsonPart = File(dir, "$key.json.part")
        jsonPart.writeText(encode(blocks))
        jsonPart.renameTo(json)
        if (!pinned) trim()
        return Uri.fromFile(jpg)
    }

    fun markChapterDone(chapterId: Long, pages: Int) {
        pinnedRoot.mkdirs()
        runCatching { File(pinnedRoot, "chapter-$chapterId.done").writeText(pages.toString()) }
    }

    fun isChapterDone(chapterId: Long): Boolean = File(pinnedRoot, "chapter-$chapterId.done").isFile

    fun chapterPageCount(chapterId: Long): Int = runCatching {
        File(pinnedRoot, "chapter-$chapterId.done").readText().trim().toInt()
    }.getOrDefault(0)

    fun sizeBytes(): Long = sizeOf(root)

    fun pinnedBytes(): Long = sizeOf(pinnedRoot)

    private fun sizeOf(dir: File): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    fun clear() {
        root.deleteRecursively()
        root.mkdirs()
        runCatching { File(root, ".version").writeText(VERSION.toString()) }
    }

    private fun trim() {
        val files = root.listFiles()?.filter { it.isFile && !it.name.startsWith(".") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_BYTES) return
        val groups = files.groupBy { it.name.substringBefore('.') }
        val oldestFirst = groups.values.sortedBy { group -> group.maxOfOrNull { it.lastModified() } ?: 0L }
        for (group in oldestFirst) {
            if (total <= MAX_BYTES) break
            for (file in group) {
                total -= file.length()
                file.delete()
            }
        }
    }

    private fun encode(blocks: List<TranslateBlock>): String {
        val arr = JSONArray()
        for (b in blocks) {
            arr.put(
                JSONObject()
                    .put("o", b.original)
                    .put("t", b.translated)
                    .put("l", b.left.toDouble())
                    .put("u", b.top.toDouble())
                    .put("r", b.right.toDouble())
                    .put("d", b.bottom.toDouble()),
            )
        }
        return JSONObject().put("v", VERSION).put("blocks", arr).toString()
    }

    private fun decode(text: String): List<TranslateBlock> {
        val rootObj = JSONObject(text)
        val arr = rootObj.optJSONArray("blocks") ?: JSONArray(text)
        val out = ArrayList<TranslateBlock>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val translated = o.optString("t", "")
            if (translated.isBlank()) continue
            out += TranslateBlock(
                original = o.optString("o", ""),
                translated = translated,
                left = o.optDouble("l").toFloat(),
                top = o.optDouble("u").toFloat(),
                right = o.optDouble("r").toFloat(),
                bottom = o.optDouble("d").toFloat(),
            )
        }
        return out
    }

    private companion object {
        const val VERSION = 4
        const val MAX_BYTES = 150L * 1024L * 1024L
    }
}
