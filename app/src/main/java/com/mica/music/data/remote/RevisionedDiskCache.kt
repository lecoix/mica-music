package com.mica.music.data.remote

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Small revision-keyed disk LRU for rematerializable remote payloads. */
internal class RevisionedDiskCache(
    private val directory: File,
    private val maxBytes: Long,
    private val maxEntries: Int,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    // Android file timestamps may have only second precision. Order live accesses explicitly.
    private val recent = linkedMapOf<String, Long>()
    private var accessSequence = 0L

    init {
        require(maxBytes >= 0L) { "Disk cache byte budget must be non-negative" }
        require(maxEntries >= 0) { "Disk cache entry budget must be non-negative" }
    }

    fun get(key: String): ByteArray? = synchronized(lock) {
        val file = fileFor(key)
        if (!file.isFile) return@synchronized null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: run {
            file.delete()
            return@synchronized null
        }
        touchLocked(file)
        bytes
    }

    fun put(key: String, bytes: ByteArray) = stage(key, bytes) { it() }

    suspend fun putGuarded(key: String, bytes: ByteArray, guard: suspend (() -> Unit) -> Unit) =
        stage(key, bytes) { publish -> guard(publish) }

    // The owner can revalidate after fsync without holding the catalog lock during the write.
    private inline fun stage(key: String, bytes: ByteArray, guard: (() -> Unit) -> Unit) {
        if (maxEntries == 0 || bytes.size.toLong() > maxBytes) return
        val target = fileFor(key)
        val temp = runCatching {
            directory.mkdirs()
            File.createTempFile(".mica-", ".tmp", directory)
        }.getOrNull() ?: return
        try {
            runCatching {
                FileOutputStream(temp).use { output ->
                    output.write(bytes)
                    output.fd.sync()
                }
            }.getOrElse { return }
            guard {
                synchronized(lock) {
                    runCatching {
                        if (replaceTargetFile(temp, target)) {
                            touchLocked(target)
                            trimLocked()
                        }
                    }
                }
            }
        } finally {
            temp.delete()
        }
    }

    private fun replaceTargetFile(temp: File, target: File): Boolean {
        val sourcePath = temp.toPath()
        val targetPath = target.toPath()
        return runCatching {
            Files.move(
                sourcePath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            true
        }.recoverCatching {
            Files.move(
                sourcePath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
            )
            true
        }.getOrDefault(false)
    }

    private fun touchLocked(file: File) {
        file.setLastModified(nowMs())
        recent.remove(file.name)
        recent[file.name] = ++accessSequence
        // One extra entry for the incoming file, even if another process removed files.
        if (recent.size.toLong() > maxEntries.toLong() + 1) recent.remove(recent.keys.first())
    }

    private fun trimLocked() {
        val files = directory.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(FILE_SUFFIX) }
        var count = files.size
        var totalBytes = files.sumOf(File::length)
        if (count <= maxEntries && totalBytes <= maxBytes) return
        // Previously unopened entries precede this instance's touches. Stat each cold entry once.
        val oldestFirst = files.map { file ->
            val sequence = recent[file.name]
            Triple(file, sequence != null, sequence ?: file.lastModified())
        }.sortedWith(compareBy({ it.second }, { it.third }, { it.first.name }))
        for ((victim, _) in oldestFirst) {
            if (count <= maxEntries && totalBytes <= maxBytes) break
            val bytes = victim.length()
            if (victim.delete()) {
                recent.remove(victim.name)
                totalBytes -= bytes
                count--
            }
        }
    }

    private fun fileFor(key: String): File = File(directory, sha256(key) + FILE_SUFFIX)

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val b = digest[i].toInt() and 0xff
            chars[i * 2] = HEX_DIGITS[b ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[b and 0x0f]
        }
        return String(chars)
    }

    private companion object {
        const val FILE_SUFFIX = ".bin"
        val HEX_DIGITS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
        )
    }
}
