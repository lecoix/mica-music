package com.mica.music.data.scanner

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.mica.music.data.DsdSupport
import com.mica.music.data.LibraryFolderSet
import com.mica.music.data.Song
import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.LyricsScanBatch
import com.mica.music.util.DiagnosticLog
import com.mica.music.util.MetadataSentinels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.FileNotFoundException
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 在用户通过 SAF 授权的目录树内递归扫描音频文件。
 */
internal object FolderScanner {

    private const val PROBE_PARALLELISM = MediaStoreScanner.PROBE_PARALLELISM
    private const val SYSTEM_EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM = 4
    private val systemQueryThreadSequence = AtomicInteger(0)

    /**
     * Third-party DocumentsProviders stay strictly serialized. Some providers ignore both thread
     * interruption and CancellationSignal after Binder entry, so cancellation must never create a
     * second concurrent AUTO query behind a stuck call. The single handoff slot only closes the
     * resume-before-worker-return race; it is not a backlog.
     */
    private val autoProviderQueryExecutor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(1),
        { runnable ->
            Thread(runnable, "mica-saf-auto-query-lane").apply {
                isDaemon = true
            }
        },
        ThreadPoolExecutor.AbortPolicy(),
    )

    /**
     * Android's built-in ExternalStorageProvider is process-local/system-owned and has been verified
     * on-device with concurrent metadata access. AUTO full-tree discovery may issue up to four child
     * queries at once; the bounded handoff queue prevents unbounded work from surviving cancellation.
     */
    private val systemExternalStorageQueryExecutor = ThreadPoolExecutor(
        SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM,
        SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM),
        { runnable ->
            Thread(
                runnable,
                "mica-saf-system-query-${systemQueryThreadSequence.incrementAndGet()}",
            ).apply { isDaemon = true }
        },
        ThreadPoolExecutor.AbortPolicy(),
    )

    internal fun autoMetadataQueryParallelism(authority: String?): Int =
        if (authority == SYSTEM_EXTERNAL_STORAGE_AUTHORITY) {
            SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM
        } else {
            1
        }

    private val audioExtensions = setOf(
        "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "ape", "wma", "alac", "aiff", "aif",
    ) + DsdSupport.extensions

    internal fun shouldIgnoreSafArtifact(name: String, isDirectory: Boolean): Boolean =
        name.startsWith(".trashed-") ||
            (isDirectory && name == ".MicaRecycle")

    internal suspend fun observeMetadata(
        context: Context,
        treeUri: Uri,
        options: ScanOptions = ScanOptions(),
        initialParentPath: String = "",
    ): SafTreeMetadataSnapshot = withContext(Dispatchers.IO) {
        val profiler = ScanProfiler("FolderMetadata")
        val observationStartedAtMs = SystemClock.elapsedRealtime()
        val discoveryQueries = DiscoveryQueryCounter()
        fun observationStats() = SafTreeMetadataObservationStats(
            // Exact only for calls we own directly. DocumentFile fallback may hide extra provider
            // queries internally, so fallback listings are reported separately rather than folded
            // into providerQueryCount.
            providerQueryCount = discoveryQueries.directQueryCount,
            directQueryCount = discoveryQueries.directQueryCount,
            fallbackListingCount = discoveryQueries.fallbackListingCount,
            wallTimeMs = (SystemClock.elapsedRealtime() - observationStartedAtMs).coerceAtLeast(0L),
        )
        val loaded = SafAutoQuerySession(context, treeUri.authority).use { querySession ->
            profiler.measureSuspend("loadDrafts") {
                loadDrafts(
                    context = context,
                    treeUri = treeUri,
                    root = null,
                    options = options,
                    profiler = profiler,
                    discoveryQueries = discoveryQueries,
                    querySession = querySession,
                    allowDocumentFileFallback = false,
                    initialParentPath = initialParentPath,
                )
            }
        }
        SafTreeMetadataSnapshot(
            entries = loaded.drafts.map { draft ->
                SafTreeMetadataEntry(
                    stableObjectKey = draft.scanSongId(),
                    mediaUri = draft.mediaUri,
                    fileName = draft.displayName.orEmpty(),
                    folderPath = draft.folderPath,
                    filePath = draft.filePath,
                    mimeType = draft.mimeType,
                    sizeBytes = draft.sizeBytes,
                    lastModifiedMs = draft.dateModifiedMs,
                    externalLyricsSignature = draft.externalLyricsSignature,
                    probeDraft = draft,
                )
            },
            discoveryReport = loaded.discoveryReport,
            videoCovers = loaded.videoCovers,
            observationStats = observationStats(),
        )
    }

    internal suspend fun observeMetadataTrees(
        context: Context,
        treeUris: List<Uri>,
        options: ScanOptions = ScanOptions(),
    ): SafTreeMetadataSnapshot = withContext(Dispatchers.IO) {
        if (treeUris.isEmpty()) {
            return@withContext SafTreeMetadataSnapshot(
                entries = emptyList(),
                discoveryReport = DiscoveryReport.of(
                    DiscoveryPartitionStatus(
                        partitionKey = DiscoveryPartitions.SAF_TREE,
                        completeness = DiscoveryCompleteness.UNAVAILABLE,
                        detail = "no-saf-trees",
                    ),
                ),
            )
        }
        if (treeUris.size == 1) {
            return@withContext observeMetadata(context, treeUris.first(), options)
        }
        val prefixes = LibraryFolderSet.rootPrefixes(context, treeUris)
        val entriesByKey = LinkedHashMap<String, SafTreeMetadataEntry>()
        val videoCovers = mutableListOf<VideoCoverFile>()
        val statuses = mutableListOf<DiscoveryPartitionStatus>()
        var totalProviderQueries = 0
        var totalDirectQueries = 0
        var totalFallbackListings = 0
        var totalWallTimeMs = 0L

        treeUris.zip(prefixes).forEach { (treeUri, prefix) ->
            val snapshot = observeMetadata(
                context = context,
                treeUri = treeUri,
                options = options,
                initialParentPath = prefix,
            )
            snapshot.entries.forEach { entry ->
                if (entry.stableObjectKey !in entriesByKey) {
                    entriesByKey[entry.stableObjectKey] = entry
                }
            }
            videoCovers += snapshot.videoCovers
            statuses += snapshot.discoveryReport.partitions[DiscoveryPartitions.SAF_TREE]
                ?: DiscoveryPartitionStatus(
                    partitionKey = DiscoveryPartitions.SAF_TREE,
                    completeness = snapshot.discoveryReport.aggregate,
                )
            totalProviderQueries += snapshot.observationStats.providerQueryCount
            totalDirectQueries += snapshot.observationStats.directQueryCount
            totalFallbackListings += snapshot.observationStats.fallbackListingCount
            totalWallTimeMs += snapshot.observationStats.wallTimeMs
        }

        SafTreeMetadataSnapshot(
            entries = entriesByKey.values.toList(),
            discoveryReport = aggregateSafTreeDiscoveryReport(statuses),
            videoCovers = videoCovers,
            observationStats = SafTreeMetadataObservationStats(
                providerQueryCount = totalProviderQueries,
                directQueryCount = totalDirectQueries,
                fallbackListingCount = totalFallbackListings,
                wallTimeMs = totalWallTimeMs,
            ),
        )
    }

    internal suspend fun resolveMediaStoreFolderPathsTrees(
        context: Context,
        treeUris: List<Uri>,
        mediaStoreUris: Set<String>,
    ): Set<String>? = withContext(Dispatchers.IO) {
        if (treeUris.isEmpty() || mediaStoreUris.isEmpty()) return@withContext null
        if (treeUris.size == 1) {
            return@withContext resolveMediaStoreFolderPaths(context, treeUris.first(), mediaStoreUris)
        }
        val prefixes = LibraryFolderSet.rootPrefixes(context, treeUris)
        val resolved = linkedSetOf<String>()
        for (rawUri in mediaStoreUris.sorted()) {
            var matched = false
            for ((treeUri, prefix) in treeUris.zip(prefixes)) {
                val paths = resolveMediaStoreFolderPaths(context, treeUri, setOf(rawUri)) ?: continue
                paths.forEach { rel ->
                    resolved += combineFolderPrefix(prefix, rel)
                }
                matched = true
                break
            }
            if (!matched) return@withContext null
        }
        resolved.takeIf { it.isNotEmpty() }
    }

    internal suspend fun verifyMissingObjectsTrees(
        context: Context,
        treeUris: List<Uri>,
        songs: Collection<Song>,
        startCursor: Int = 0,
        budget: SafMissingVerificationBudget = SafMissingVerificationBudget.Default,
    ): SafIndependentMissingVerificationResult = withContext(Dispatchers.IO) {
        if (treeUris.isEmpty()) {
            return@withContext SafIndependentMissingVerificationResult(
                verifiedMissingStableObjectKeys = emptySet(),
                presentStableObjectKeys = emptySet(),
                indeterminateStableObjectKeys = songs.mapTo(linkedSetOf(), Song::id),
                nextCursor = startCursor,
            )
        }
        if (treeUris.size == 1) {
            return@withContext verifyMissingObjects(context, treeUris.first(), songs, startCursor, budget)
        }
        val authorities = treeUris.mapNotNullTo(linkedSetOf()) { it.authority }
        val primaryAuthority = if (authorities.size == 1) authorities.first() else null
        SafAutoQuerySession(context, primaryAuthority).use { querySession ->
            verifyMissingObjectsBoundedMultiAuthority(
                allowedAuthorities = authorities,
                songs = songs,
                startCursor = startCursor,
                budget = budget,
                queryDocumentExists = querySession::queryDocumentExists,
            )
        }
    }

    private suspend fun verifyMissingObjectsBoundedMultiAuthority(
        allowedAuthorities: Set<String>,
        songs: Collection<Song>,
        startCursor: Int,
        budget: SafMissingVerificationBudget,
        elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
        queryDocumentExists: suspend (Uri) -> Boolean,
    ): SafIndependentMissingVerificationResult {
        val startedAtMs = elapsedRealtimeMs()
        val targets = songs.distinctBy(Song::id).sortedBy(Song::id)
        val cursor = startCursor.coerceIn(0, targets.size)
        val missing = linkedSetOf<String>()
        val present = linkedSetOf<String>()
        val indeterminate = linkedSetOf<String>()
        var queryCount = 0
        var processedCount = 0
        var budgetExhausted = false
        if (cursor >= targets.size) {
            return SafIndependentMissingVerificationResult(
                verifiedMissingStableObjectKeys = emptySet(),
                presentStableObjectKeys = emptySet(),
                indeterminateStableObjectKeys = emptySet(),
                wallTimeMs = 0L,
                nextCursor = targets.size,
            )
        }
        fun elapsedMs(): Long = (elapsedRealtimeMs() - startedAtMs).coerceAtLeast(0L)
        for (index in cursor until targets.size) {
            if (
                processedCount >= budget.maxObjects ||
                queryCount >= budget.maxQueries ||
                elapsedMs() >= budget.maxWallTimeMs
            ) {
                budgetExhausted = true
                break
            }
            val song = targets[index]
            val uri = runCatching { Uri.parse(song.mediaUri) }.getOrNull()
            if (uri == null || uri.authority !in allowedAuthorities) {
                indeterminate += song.id
                processedCount += 1
                break
            }
            val remainingMs = (budget.maxWallTimeMs - elapsedMs()).coerceAtLeast(0L)
            if (remainingMs == 0L) {
                budgetExhausted = true
                break
            }
            try {
                queryCount += 1
                val exists = withTimeoutOrNull(remainingMs) {
                    queryDocumentExists(uri)
                }
                if (exists == null) {
                    budgetExhausted = true
                    break
                }
                if (exists) {
                    present += song.id
                } else {
                    missing += song.id
                }
                processedCount += 1
                if (exists) break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (isConfirmedMissingDocumentFailure(uri.authority, error)) {
                    missing += song.id
                    processedCount += 1
                } else {
                    indeterminate += song.id
                    processedCount += 1
                    break
                }
            }
        }
        val nextCursor = (cursor + processedCount).coerceAtMost(targets.size)
        val hasMore = nextCursor < targets.size
        return SafIndependentMissingVerificationResult(
            verifiedMissingStableObjectKeys = missing,
            presentStableObjectKeys = present,
            indeterminateStableObjectKeys = indeterminate,
            providerQueryCount = queryCount,
            wallTimeMs = elapsedMs(),
            nextCursor = nextCursor,
            hasMore = hasMore,
            budgetExhausted = budgetExhausted && hasMore,
        )
    }

    internal suspend fun observeTargetedMetadataTrees(
        context: Context,
        treeUris: List<Uri>,
        folderPaths: Set<String>,
        options: ScanOptions = ScanOptions(),
        retainProbeDrafts: Boolean = false,
    ): SafTargetedMetadataSnapshot = withContext(Dispatchers.IO) {
        if (treeUris.size == 1) {
            return@withContext observeTargetedMetadata(
                context = context,
                treeUri = treeUris.first(),
                folderPaths = folderPaths,
                options = options,
                retainProbeDrafts = retainProbeDrafts,
            )
        }
        val requested = folderPaths.asSequence().map { it.trim('/') }.toCollection(linkedSetOf())
        if (requested.isEmpty() || treeUris.isEmpty()) {
            return@withContext SafTargetedMetadataSnapshot(
                entries = emptyList(),
                requestedFolderPaths = requested,
                completeFolderPaths = emptySet(),
                failedFolderPaths = requested,
            )
        }
        val prefixes = LibraryFolderSet.rootPrefixes(context, treeUris)
        val entriesByKey = LinkedHashMap<String, SafTreeMetadataEntry>()
        val videoCovers = mutableListOf<VideoCoverFile>()
        val completeFolders = linkedSetOf<String>()
        val failedFolders = linkedSetOf<String>()
        var totalProviderQueries = 0
        var totalDirectQueries = 0
        var totalWallTimeMs = 0L

        val matchedRequests = linkedSetOf<String>()
        treeUris.zip(prefixes).forEach { (treeUri, prefix) ->
            val relToFull = linkedMapOf<String, String>()
            requested.forEach { fullPath ->
                val rel = stripFolderPrefix(fullPath, prefix) ?: return@forEach
                relToFull[rel] = fullPath
                matchedRequests += fullPath
            }
            if (relToFull.isEmpty()) return@forEach
            val sub = observeTargetedMetadata(
                context = context,
                treeUri = treeUri,
                folderPaths = relToFull.keys,
                options = options,
                retainProbeDrafts = retainProbeDrafts,
            )
            sub.entries.forEach { entry ->
                val prefixedFolder = combineFolderPrefix(prefix, entry.folderPath)
                val prefixedFilePath = combineFolderPrefix(prefix, entry.filePath)
                val prefixedDraft = entry.probeDraft?.copy(
                    folderPath = prefixedFolder,
                    filePath = prefixedFilePath,
                )
                val prefixedEntry = entry.copy(
                    folderPath = prefixedFolder,
                    filePath = prefixedFilePath,
                    probeDraft = prefixedDraft,
                )
                if (prefixedEntry.stableObjectKey !in entriesByKey) {
                    entriesByKey[prefixedEntry.stableObjectKey] = prefixedEntry
                }
            }
            sub.videoCovers.forEach { cover ->
                videoCovers += cover.copy(
                    folderPath = combineFolderPrefix(prefix, cover.folderPath),
                )
            }
            sub.completeFolderPaths.forEach { rel ->
                relToFull[rel]?.let(completeFolders::add)
            }
            sub.failedFolderPaths.forEach { rel ->
                relToFull[rel]?.let(failedFolders::add)
            }
            totalProviderQueries += sub.observationStats.providerQueryCount
            totalDirectQueries += sub.observationStats.directQueryCount
            totalWallTimeMs += sub.observationStats.wallTimeMs
        }
        requested.filterNot { it in matchedRequests }.forEach(failedFolders::add)

        SafTargetedMetadataSnapshot(
            entries = entriesByKey.values.toList(),
            videoCovers = videoCovers,
            requestedFolderPaths = requested,
            completeFolderPaths = completeFolders,
            failedFolderPaths = failedFolders,
            observationStats = SafTreeMetadataObservationStats(
                providerQueryCount = totalProviderQueries,
                directQueryCount = totalDirectQueries,
                fallbackListingCount = 0,
                wallTimeMs = totalWallTimeMs,
            ),
        )
    }

    suspend fun scanTrees(
        context: Context,
        treeUris: List<Uri>,
        options: ScanOptions = ScanOptions(),
        cachedSongs: List<Song> = emptyList(),
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)? = null,
    ): ScanResult = withContext(Dispatchers.IO) {
        if (treeUris.isEmpty()) {
            val profiler = ScanProfiler("Folder")
            return@withContext unavailableFolderResult(profiler, "No SAF trees configured")
        }
        if (treeUris.size == 1) {
            return@withContext scan(
                context = context,
                treeUri = treeUris.first(),
                options = options,
                cachedSongs = cachedSongs,
                onProgress = onProgress,
                onLyricsBatch = onLyricsBatch,
            )
        }
        val profiler = ScanProfiler("FolderMulti")
        AudioMetadataProbe.clearArtCache()
        val prefixes = LibraryFolderSet.rootPrefixes(context, treeUris)
        val mergedDraftsById = LinkedHashMap<String, TrackDraft>()
        val mergedVideoCovers = mutableListOf<VideoCoverFile>()
        val statuses = mutableListOf<DiscoveryPartitionStatus>()

        treeUris.zip(prefixes).forEach { (treeUri, prefix) ->
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.isDirectory) {
                statuses += DiscoveryPartitionStatus(
                    partitionKey = DiscoveryPartitions.SAF_TREE,
                    completeness = DiscoveryCompleteness.UNAVAILABLE,
                    detail = "Cannot resolve SAF tree: $prefix",
                )
                return@forEach
            }
            val loaded = profiler.measureSuspend("loadDrafts[$prefix]") {
                loadDrafts(
                    context = context,
                    treeUri = treeUri,
                    root = root,
                    options = options,
                    profiler = profiler,
                    initialParentPath = prefix,
                )
            }
            loaded.drafts.forEach { draft ->
                val id = draft.scanSongId()
                if (id !in mergedDraftsById) {
                    mergedDraftsById[id] = draft
                }
            }
            mergedVideoCovers += loaded.videoCovers
            statuses += loaded.discoveryReport.partitions[DiscoveryPartitions.SAF_TREE]
                ?: DiscoveryPartitionStatus(
                    partitionKey = DiscoveryPartitions.SAF_TREE,
                    completeness = loaded.discoveryReport.aggregate,
                )
        }

        val aggregatedReport = aggregateSafTreeDiscoveryReport(statuses)
        if (aggregatedReport.aggregate != DiscoveryCompleteness.COMPLETE) {
            return@withContext ScanResult(
                songs = emptyList(),
                totalSizeMb = 0,
                performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
                discoveryReport = aggregatedReport,
                folderVideoFiles = mergedVideoCovers,
            )
        }
        val drafts = mergedDraftsById.values.toList().withinScanScope(options)
        if (drafts.isEmpty()) {
            return@withContext ScanResult(
                songs = emptyList(),
                totalSizeMb = 0,
                performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
                discoveryReport = aggregatedReport,
                folderVideoFiles = mergedVideoCovers,
            )
        }
        probeLoadedDrafts(
            context = context,
            drafts = drafts,
            videoCovers = mergedVideoCovers,
            discoveryReport = aggregatedReport,
            options = options,
            cachedSongs = cachedSongs,
            profiler = profiler,
            onProgress = onProgress,
            onLyricsBatch = onLyricsBatch,
        )
    }

    suspend fun scanArtworkForSongsTrees(
        context: Context,
        treeUris: List<Uri>,
        songIds: Set<String>,
        cachedSongs: List<Song>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): ScanResult {
        val anchor = treeUris.firstOrNull() ?: return ScanResult(songs = emptyList(), totalSizeMb = 0)
        return scanArtworkForSongs(
            context = context,
            treeUri = anchor,
            songIds = songIds,
            cachedSongs = cachedSongs,
            onProgress = onProgress,
        )
    }

    private fun aggregateSafTreeDiscoveryReport(
        statuses: List<DiscoveryPartitionStatus>,
    ): DiscoveryReport {
        if (statuses.isEmpty()) {
            return DiscoveryReport.of(
                DiscoveryPartitionStatus(
                    partitionKey = DiscoveryPartitions.SAF_TREE,
                    completeness = DiscoveryCompleteness.UNAVAILABLE,
                    detail = "no-saf-trees",
                ),
            )
        }
        val completeness = when {
            statuses.all { it.completeness == DiscoveryCompleteness.COMPLETE } ->
                DiscoveryCompleteness.COMPLETE
            statuses.all { it.completeness == DiscoveryCompleteness.UNAVAILABLE } ->
                DiscoveryCompleteness.UNAVAILABLE
            else -> DiscoveryCompleteness.PARTIAL
        }
        val detail = statuses.mapNotNull { it.detail.takeIf(String::isNotBlank) }.joinToString("; ")
        return DiscoveryReport.of(
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.SAF_TREE,
                completeness = completeness,
                detail = detail,
            ),
        )
    }

    private fun combineFolderPrefix(prefix: String, relative: String): String {
        val cleanPrefix = prefix.trim('/')
        val cleanRelative = relative.trim('/')
        return when {
            cleanPrefix.isEmpty() -> cleanRelative
            cleanRelative.isEmpty() -> cleanPrefix
            else -> "$cleanPrefix/$cleanRelative"
        }
    }

    private fun stripFolderPrefix(fullPath: String, prefix: String): String? {
        val cleanFull = fullPath.trim('/')
        val cleanPrefix = prefix.trim('/')
        if (cleanPrefix.isEmpty()) return cleanFull
        return when {
            cleanFull == cleanPrefix -> ""
            cleanFull.startsWith("$cleanPrefix/") -> cleanFull.removePrefix("$cleanPrefix/")
            else -> null
        }
    }

    /**
     * Resolves exact MediaStore row notifications to SAF-relative parent folders. This is only a
     * hint accelerator: any ambiguous/collection/deleted/outside-tree row returns null so AUTO falls
     * back to a full SAF walk.
     */
    internal suspend fun resolveMediaStoreFolderPaths(
        context: Context,
        treeUri: Uri,
        mediaStoreUris: Set<String>,
    ): Set<String>? = withContext(Dispatchers.IO) {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            treeUri.authority != SYSTEM_EXTERNAL_STORAGE_AUTHORITY ||
            mediaStoreUris.isEmpty()
        ) return@withContext null

        val treeDocumentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrNull() ?: return@withContext null
        val separator = treeDocumentId.indexOf(':')
        if (separator <= 0) return@withContext null
        val treeVolume = treeDocumentId.substring(0, separator)
        if (treeVolume != "primary") return@withContext null
        val treeRootPath = normalizeRelativePath(treeDocumentId.substring(separator + 1))
        val resolver = context.contentResolver
        val resolved = linkedSetOf<String>()
        val projection = arrayOf(
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.VOLUME_NAME,
        )
        mediaStoreUris.sorted().forEach { rawUri ->
            val uri = runCatching { Uri.parse(rawUri) }.getOrNull()
                ?: return@withContext null
            if (
                uri.scheme != "content" ||
                uri.authority != MediaStore.AUTHORITY ||
                uri.lastPathSegment?.toLongOrNull() == null
            ) return@withContext null
            val row = try {
                resolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val relativeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val volumeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                    if (relativeIndex < 0 || volumeIndex < 0) return@use null
                    cursor.getString(relativeIndex).orEmpty() to cursor.getString(volumeIndex).orEmpty()
                }
            } catch (_: Throwable) {
                null
            } ?: return@withContext null
            if (row.second != MediaStore.VOLUME_EXTERNAL_PRIMARY) return@withContext null
            val relativeFolder = normalizeRelativePath(row.first)
            val folderPath = when {
                treeRootPath.isEmpty() -> relativeFolder
                relativeFolder == treeRootPath -> ""
                relativeFolder.startsWith("$treeRootPath/") ->
                    relativeFolder.removePrefix("$treeRootPath/")
                else -> return@withContext null
            }
            resolved += folderPath
        }
        resolved.takeIf { it.isNotEmpty() }
    }

    private fun normalizeRelativePath(path: String): String =
        path.split('/').filter(String::isNotBlank).joinToString("/")

    internal suspend fun verifyMissingObjects(
        context: Context,
        treeUri: Uri,
        songs: Collection<Song>,
        startCursor: Int = 0,
        budget: SafMissingVerificationBudget = SafMissingVerificationBudget.Default,
    ): SafIndependentMissingVerificationResult = withContext(Dispatchers.IO) {
        SafAutoQuerySession(context, treeUri.authority).use { querySession ->
            verifyMissingObjectsBounded(
                treeAuthority = treeUri.authority,
                songs = songs,
                startCursor = startCursor,
                budget = budget,
                queryDocumentExists = querySession::queryDocumentExists,
            )
        }
    }

    internal suspend fun verifyMissingObjectsBounded(
        treeAuthority: String?,
        songs: Collection<Song>,
        startCursor: Int = 0,
        budget: SafMissingVerificationBudget = SafMissingVerificationBudget.Default,
        elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
        queryDocumentExists: suspend (Uri) -> Boolean,
    ): SafIndependentMissingVerificationResult {
        val startedAtMs = elapsedRealtimeMs()
        val targets = songs.distinctBy(Song::id).sortedBy(Song::id)
        val cursor = startCursor.coerceIn(0, targets.size)
        val missing = linkedSetOf<String>()
        val present = linkedSetOf<String>()
        val indeterminate = linkedSetOf<String>()
        var queryCount = 0
        var processedCount = 0
        var budgetExhausted = false
        if (cursor >= targets.size) {
            return SafIndependentMissingVerificationResult(
                verifiedMissingStableObjectKeys = emptySet(),
                presentStableObjectKeys = emptySet(),
                indeterminateStableObjectKeys = emptySet(),
                wallTimeMs = 0L,
                nextCursor = targets.size,
            )
        }

        fun elapsedMs(): Long =
            (elapsedRealtimeMs() - startedAtMs).coerceAtLeast(0L)

        for (index in cursor until targets.size) {
            if (
                processedCount >= budget.maxObjects ||
                queryCount >= budget.maxQueries ||
                elapsedMs() >= budget.maxWallTimeMs
            ) {
                budgetExhausted = true
                break
            }

            val song = targets[index]
            val uri = runCatching { Uri.parse(song.mediaUri) }.getOrNull()
            if (uri == null || uri.authority != treeAuthority) {
                indeterminate += song.id
                processedCount += 1
                break
            }

            val remainingMs = (budget.maxWallTimeMs - elapsedMs()).coerceAtLeast(0L)
            if (remainingMs == 0L) {
                budgetExhausted = true
                break
            }
            try {
                queryCount += 1
                val exists = withTimeoutOrNull(remainingMs) {
                    queryDocumentExists(uri)
                }
                if (exists == null) {
                    budgetExhausted = true
                    break
                }
                if (exists) {
                    present += song.id
                } else {
                    missing += song.id
                }
                processedCount += 1
                if (exists) break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (isConfirmedMissingDocumentFailure(uri.authority, error)) {
                    missing += song.id
                    processedCount += 1
                } else {
                    indeterminate += song.id
                    processedCount += 1
                    break
                }
            }
        }

        val nextCursor = cursor + processedCount
        val hasMore = nextCursor < targets.size
        return SafIndependentMissingVerificationResult(
            verifiedMissingStableObjectKeys = missing,
            presentStableObjectKeys = present,
            indeterminateStableObjectKeys = indeterminate,
            providerQueryCount = queryCount,
            wallTimeMs = elapsedMs(),
            nextCursor = nextCursor,
            hasMore = hasMore,
            budgetExhausted = budgetExhausted && hasMore,
        )
    }

    /**
     * Android's built-in ExternalStorageProvider can parcel a missing document as an
     * IllegalArgumentException whose message embeds the provider-side FileNotFoundException instead
     * of preserving it in the Throwable cause chain. Only recognize that narrow platform shape;
     * third-party DocumentsProviders remain fail-closed as indeterminate.
     */
    internal fun isConfirmedMissingDocumentFailure(
        authority: String?,
        error: Throwable,
    ): Boolean {
        var current: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<Throwable, Boolean>(),
        )
        while (current != null && seen.add(current)) {
            if (current is FileNotFoundException) return true
            current = current.cause
        }
        if (authority != SYSTEM_EXTERNAL_STORAGE_AUTHORITY) return false
        val message = error.message.orEmpty()
        return error is IllegalArgumentException &&
            "FileNotFoundException" in message &&
            "Missing file for " in message &&
            "Failed to determine if " in message
    }

    internal suspend fun observeTargetedMetadata(
        context: Context,
        treeUri: Uri,
        folderPaths: Set<String>,
        options: ScanOptions = ScanOptions(),
        retainProbeDrafts: Boolean = false,
    ): SafTargetedMetadataSnapshot = withContext(Dispatchers.IO) {
        val requested = folderPaths
            .asSequence()
            .map { it.trim('/') }
            .toCollection(linkedSetOf())
        val observationStartedAtMs = SystemClock.elapsedRealtime()
        val discoveryQueries = DiscoveryQueryCounter()
        if (requested.isEmpty()) {
            return@withContext SafTargetedMetadataSnapshot(
                entries = emptyList(),
                requestedFolderPaths = emptySet(),
                completeFolderPaths = emptySet(),
                observationStats = SafTreeMetadataObservationStats(
                    wallTimeMs = 0L,
                ),
            )
        }

        val audioFiles = mutableListOf<AudioFileEntry>()
        val lyricFiles = mutableListOf<LyricFileEntry>()
        val videoCovers = mutableListOf<VideoCoverFile>()
        val completeFolders = linkedSetOf<String>()
        val failedFolders = linkedSetOf<String>()
        val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val documentIdByPath = mutableMapOf("" to rootDocumentId)
        val rowsByDocumentId = mutableMapOf<String, List<SafDocumentRow>>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        SafAutoQuerySession(context, treeUri.authority).use { querySession ->
            suspend fun children(documentId: String): List<SafDocumentRow> {
                rowsByDocumentId[documentId]?.let { return it }
                val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
                discoveryQueries.directQueryCount += 1
                return querySession.queryChildren(uri, projection).also { rows ->
                    rowsByDocumentId[documentId] = rows
                }
            }

            suspend fun resolveFolderDocumentId(folderPath: String): String {
                documentIdByPath[folderPath]?.let { return it }
                var currentPath = ""
                var currentDocumentId = rootDocumentId
                folderPath.split('/').filter(String::isNotBlank).forEach { segment ->
                    val nextPath = if (currentPath.isEmpty()) segment else "$currentPath/$segment"
                    val cached = documentIdByPath[nextPath]
                    if (cached != null) {
                        currentPath = nextPath
                        currentDocumentId = cached
                        return@forEach
                    }
                    val row = children(currentDocumentId).firstOrNull { candidate ->
                        candidate.mimeType == DocumentsContract.Document.MIME_TYPE_DIR &&
                            candidate.name == segment
                    } ?: error("Cannot resolve SAF validation folder: $nextPath")
                    currentPath = nextPath
                    currentDocumentId = row.documentId
                    documentIdByPath[currentPath] = currentDocumentId
                }
                return currentDocumentId
            }

            requested.sortedWith(compareBy<String>({ it.count { ch -> ch == '/' } }, { it })).forEach { folderPath ->
                try {
                    val documentId = resolveFolderDocumentId(folderPath)
                    children(documentId).forEach { row ->
                        val isDirectory = row.mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                        if (shouldIgnoreSafArtifact(row.name, isDirectory) || isDirectory) return@forEach
                        collectFileEntry(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, row.documentId),
                            name = row.name,
                            mime = row.mimeType,
                            size = row.sizeBytes,
                            lastModified = row.lastModifiedMs,
                            folderPath = folderPath,
                            audioOut = audioFiles,
                            lyricOut = lyricFiles,
                            videoOut = videoCovers,
                        )
                    }
                    completeFolders += folderPath
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    failedFolders += folderPath
                }
            }
        }

        val lyricsByAudioKey = lyricFiles.groupBy { lyricsKey(it.folderPath, it.baseName) }
        val scannedAt = System.currentTimeMillis()
        val entries = audioFiles.mapNotNull { entry ->
            val name = entry.name
            val ext = name.substringAfterLast('.', "").lowercase()
            val mime = entry.mimeType.ifBlank {
                when (ext) {
                    "flac" -> "audio/flac"
                    "m4a", "alac" -> "audio/mp4"
                    "dsf", "dff", "dsdiff" -> DsdSupport.mimeForExtension(ext)
                    "mp3" -> "audio/mpeg"
                    "ogg", "opus" -> "audio/ogg"
                    "wav" -> "audio/wav"
                    else -> "audio/*"
                }
            }
            if (!mime.startsWith("audio/") && ext !in audioExtensions) return@mapNotNull null
            val title = name.substringBeforeLast('.').ifBlank { name }
            val typedExternalLyricsRefs =
                lyricsByAudioKey[lyricsKey(entry.folderPath, title)].orEmpty().toExternalLyricsRefs()
            val draft = TrackDraft(
                mediaStoreId = 0L,
                title = title,
                artist = MetadataSentinels.PERSISTED_UNKNOWN_ARTIST,
                album = MetadataSentinels.PERSISTED_UNKNOWN_ALBUM,
                albumId = 0L,
                durationSec = 0,
                mimeType = mime,
                displayName = name,
                sizeBytes = entry.sizeBytes,
                bitrateBpsFromStore = 0,
                mediaUri = entry.uri.toString(),
                coverColorArgb = CoverColorExtractor.FALLBACK_ARGB,
                folderPath = entry.folderPath,
                filePath = buildString {
                    if (entry.folderPath.isNotBlank()) {
                        append(entry.folderPath.trimEnd('/'))
                        append('/')
                    }
                    append(name)
                },
                dateAddedMs = scannedAt,
                dateModifiedMs = entry.lastModifiedMs.coerceAtLeast(0L),
                externalLyricsParent = null,
                externalLyricsUris = typedExternalLyricsRefs.externalLyricsUris(),
                externalLrcUris = typedExternalLyricsRefs.externalLyricsUris("lrc"),
                externalTtmlUris = typedExternalLyricsRefs.externalLyricsUris("ttml"),
                externalLyricsSignature = typedExternalLyricsRefs.externalLyricsSignature(),
            )
            SafTreeMetadataEntry(
                stableObjectKey = draft.scanSongId(),
                mediaUri = draft.mediaUri,
                fileName = draft.displayName.orEmpty(),
                folderPath = draft.folderPath,
                filePath = draft.filePath,
                mimeType = draft.mimeType,
                sizeBytes = draft.sizeBytes,
                lastModifiedMs = draft.dateModifiedMs,
                externalLyricsSignature = draft.externalLyricsSignature,
                probeDraft = draft.takeIf { retainProbeDrafts },
            )
        }

        SafTargetedMetadataSnapshot(
            entries = entries,
            videoCovers = videoCovers,
            requestedFolderPaths = requested,
            completeFolderPaths = completeFolders,
            failedFolderPaths = failedFolders,
            observationStats = SafTreeMetadataObservationStats(
                providerQueryCount = discoveryQueries.directQueryCount,
                directQueryCount = discoveryQueries.directQueryCount,
                fallbackListingCount = 0,
                wallTimeMs = (SystemClock.elapsedRealtime() - observationStartedAtMs).coerceAtLeast(0L),
            ),
        )
    }

    suspend fun scanArtworkForSongs(
        context: Context,
        treeUri: Uri,
        songIds: Set<String>,
        cachedSongs: List<Song>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): ScanResult = withContext(Dispatchers.IO) {
        val profiler = ScanProfiler("FolderArtworkDirect")
        val targets = cachedSongs.filter { it.id in songIds }
        if (targets.isEmpty()) {
            return@withContext ScanResult(
                songs = emptyList(),
                totalSizeMb = 0,
                performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
            )
        }
        val systemProvider = treeUri.authority == "com.android.externalstorage.documents"
        val parallelism = if (systemProvider) 4 else 1
        val done = AtomicInteger(0)
        val songs = mutableListOf<Song>()
        targets.chunked(parallelism).forEach { chunk ->
            val batch = coroutineScope {
                chunk.map { song ->
                    async {
                        profiler.measure("artworkHydrate") {
                            runCatching { AudioMetadataProbe.hydrateArtwork(context, song) }
                                .getOrElse { song }
                        }.also {
                            onProgress?.invoke(done.incrementAndGet(), targets.size)
                        }
                    }
                }.awaitAll()
            }
            songs += batch
        }
        ScanResult(
            songs = songs,
            totalSizeMb = (targets.sumOf { it.sizeBytes.coerceAtLeast(0L) } / (1024L * 1024L)).toInt(),
            performanceSummary = profiler.finish(
                total = targets.size,
                reused = targets.count { cached -> songs.firstOrNull { it.id == cached.id } == cached },
                probed = targets.size,
            ),
        )
    }

    suspend fun scan(
        context: Context,
        treeUri: Uri,
        options: ScanOptions = ScanOptions(),
        cachedSongs: List<Song> = emptyList(),
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)? = null,
    ): ScanResult = withContext(Dispatchers.IO) {
        val profiler = ScanProfiler("Folder")
        AudioMetadataProbe.clearArtCache()
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext unavailableFolderResult(
                profiler = profiler,
                detail = "Cannot resolve SAF tree",
            )
        if (!root.isDirectory) {
            return@withContext unavailableFolderResult(
                profiler = profiler,
                detail = "SAF root is not a directory",
            )
        }

        val loaded = profiler.measureSuspend("loadDrafts") {
            loadDrafts(context, treeUri, root, options, profiler)
        }
        if (loaded.discoveryReport.aggregate != DiscoveryCompleteness.COMPLETE) {
            return@withContext ScanResult(
                songs = emptyList(),
                totalSizeMb = 0,
                performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
                discoveryReport = loaded.discoveryReport,
                folderVideoFiles = loaded.videoCovers,
            )
        }
        val drafts = loaded.drafts.withinScanScope(options)
        if (drafts.isEmpty()) {
            return@withContext ScanResult(
                songs = emptyList(),
                totalSizeMb = 0,
                performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
                discoveryReport = loaded.discoveryReport,
                folderVideoFiles = loaded.videoCovers,
            )
        }
        probeLoadedDrafts(
            context = context,
            drafts = drafts,
            videoCovers = loaded.videoCovers,
            discoveryReport = loaded.discoveryReport,
            options = options,
            cachedSongs = cachedSongs,
            profiler = profiler,
            onProgress = onProgress,
            onLyricsBatch = onLyricsBatch,
        )
    }

    private suspend fun probeLoadedDrafts(
        context: Context,
        drafts: List<TrackDraft>,
        videoCovers: List<VideoCoverFile>,
        discoveryReport: DiscoveryReport,
        options: ScanOptions,
        cachedSongs: List<Song>,
        profiler: ScanProfiler,
        onProgress: ((done: Int, total: Int) -> Unit)?,
        onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
    ): ScanResult {
        val cachedById = cachedSongs.associateBy { it.id }
        val reused = AtomicInteger(0)
        val probed = AtomicInteger(0)
        val technicalFailed = AtomicInteger(0)
        val lyricsReadFailed = AtomicInteger(0)

        val songs = mutableListOf<Song>()
        if (!options.deepMetadataProbe) {
            var done = 0
            drafts.chunked(PROBE_PARALLELISM).forEach { chunk ->
                val batch = chunk.map { draft ->
                val forceRefreshLyrics = draft.forceRefreshLyricsFor(options)
                val forceRefreshArtwork = draft.forceRefreshArtworkFor(options)
                draft.reusableCachedSong(
                    context = context,
                    cachedById = cachedById,
                    requireDirectLyrics = draft.externalLyricsUris.isNotEmpty(),
                    requireFreshEmbeddedLyrics = draft.mayContainMp4EmbeddedLyrics(),
                    forceRefreshLyrics = forceRefreshLyrics,
                    forceRefreshArtwork = forceRefreshArtwork,
                    onReuseMiss = profiler::recordReuseMiss,
                )?.let { song ->
                    ScannedSong(song.withDraftLocation(draft)).also { reused.incrementAndGet() }
                }
                    ?: profiler.measure("quickSong") {
                        probed.incrementAndGet()
                        AudioMetadataProbe.quickSong(
                            context = context,
                            draft = draft,
                            profiler = profiler,
                            cachedSong = draft.unchangedCachedSongForProbe(
                                cachedById,
                                forceRefreshLyrics,
                            ),
                        )
                    }
                }
                songs += persistScannedLyricsBatches(
                    batch.filterForDuration(options),
                    lyricsReadFailed,
                    profiler,
                    onLyricsBatch,
                )
                done += chunk.size
                onProgress?.invoke(done, drafts.size)
            }
        } else {
            val total = drafts.size
            val done = AtomicInteger(0)
            val semaphore = Semaphore(PROBE_PARALLELISM)
            drafts.chunked(PROBE_PARALLELISM).forEach { chunk ->
                val batch = coroutineScope {
                    chunk.map { draft ->
                    async {
                        semaphore.withPermit {
                            val forceRefreshLyrics = draft.forceRefreshLyricsFor(options)
                            val forceRefreshArtwork = draft.forceRefreshArtworkFor(options)
                            val song = draft.reusableCachedSong(
                                context = context,
                                cachedById = cachedById,
                                requireDeepMetadata = true,
                                requireDirectLyrics = draft.externalLyricsUris.isNotEmpty(),
                                requireFreshEmbeddedLyrics = draft.mayContainMp4EmbeddedLyrics(),
                                forceRefreshLyrics = forceRefreshLyrics,
                                forceRefreshArtwork = forceRefreshArtwork,
                                onReuseMiss = profiler::recordReuseMiss,
                            )
                                ?.let { cached ->
                                    ScannedSong(cached.withDraftLocation(draft)).also { reused.incrementAndGet() }
                                }
                                ?: profiler.measure("probeTrack") {
                                    probed.incrementAndGet()
                                    AudioMetadataProbe.probeTrack(
                                        context = context,
                                        draft = draft,
                                        profiler = profiler,
                                        cachedSong = draft.unchangedCachedSongForProbe(
                                            cachedById,
                                            forceRefreshLyrics,
                                        ),
                                        technicalProbeFailures = technicalFailed,
                                    )
                                }
                            onProgress?.invoke(done.incrementAndGet(), total)
                            song
                        }
                    }
                }.awaitAll()
                }
                songs += persistScannedLyricsBatches(
                    batch.filterForDuration(options),
                    lyricsReadFailed,
                    profiler,
                    onLyricsBatch,
                )
            }
        }

        val totalBytes = drafts.sumOf { it.sizeBytes }
        val summary = profiler.finish(
            total = drafts.size,
            reused = reused.get(),
            probed = probed.get(),
        )
        return ScanResult(
            songs = MusicVideoMatcher.attach(
                attachVideoCovers(songs, videoCovers),
                videoCovers,
            ),
            totalSizeMb = (totalBytes / (1024 * 1024)).toInt(),
            performanceSummary = summary,
            probeStats = ScanProbeStats(
                technicalFailed = technicalFailed.get(),
                lyricsReadFailed = lyricsReadFailed.get(),
            ),
            discoveryReport = discoveryReport,
            folderVideoFiles = videoCovers,
        )
    }

    internal fun Song.withDraftLocation(draft: TrackDraft): Song {
        val nextFileName = draft.displayName?.takeIf(String::isNotBlank) ?: fileName
        return if (folderPath == draft.folderPath && filePath == draft.filePath && fileName == nextFileName) {
            this
        } else {
            copy(
                folderPath = draft.folderPath,
                filePath = draft.filePath,
                fileName = nextFileName,
            )
        }
    }

    private fun unavailableFolderResult(
        profiler: ScanProfiler,
        detail: String,
    ): ScanResult = ScanResult(
        songs = emptyList(),
        totalSizeMb = 0,
        performanceSummary = profiler.finish(total = 0, reused = 0, probed = 0),
        discoveryReport = DiscoveryReport.of(
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.SAF_TREE,
                completeness = DiscoveryCompleteness.UNAVAILABLE,
                detail = detail,
            ),
        ),
    )

    private suspend fun loadDrafts(
        context: Context,
        treeUri: Uri,
        root: DocumentFile?,
        options: ScanOptions,
        profiler: ScanProfiler,
        discoveryQueries: DiscoveryQueryCounter? = null,
        querySession: SafAutoQuerySession? = null,
        allowDocumentFileFallback: Boolean = true,
        initialParentPath: String = "",
    ): LoadedFolderFiles {
        val files = mutableListOf<AudioFileEntry>()
        val lyricFiles = mutableListOf<LyricFileEntry>()
        val videoCovers = mutableListOf<VideoCoverFile>()
        var queryError: Throwable? = null
        try {
            profiler.measureSuspend("loadDrafts.query") {
                val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
                if (
                    querySession != null &&
                    autoMetadataQueryParallelism(treeUri.authority) > 1
                ) {
                    collectLibraryFilesParallel(
                        treeUri = treeUri,
                        rootDocumentId = rootDocumentId,
                        options = options,
                        audioOut = files,
                        lyricOut = lyricFiles,
                        videoOut = videoCovers,
                        discoveryQueries = discoveryQueries,
                        querySession = querySession,
                        initialParentPath = initialParentPath,
                    )
                } else {
                    collectLibraryFiles(
                        context = context,
                        treeUri = treeUri,
                        documentId = rootDocumentId,
                        parentPath = initialParentPath,
                        options = options,
                        audioOut = files,
                        lyricOut = lyricFiles,
                        videoOut = videoCovers,
                        discoveryQueries = discoveryQueries,
                        querySession = querySession,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            queryError = error
        }
        val loadedByQuery = queryError == null
        val fallbackComplete = if (
            !loadedByQuery &&
            queryError !is SafIncompleteCursorException &&
            allowDocumentFileFallback &&
            root != null
        ) {
            files.clear()
            lyricFiles.clear()
            videoCovers.clear()
            profiler.measure("loadDrafts.fallback") {
                collectLibraryFilesFallback(
                    dir = root,
                    parentPath = initialParentPath,
                    options = options,
                    audioOut = files,
                    lyricOut = lyricFiles,
                    videoOut = videoCovers,
                    discoveryQueries = discoveryQueries,
                )
            }
        } else {
            loadedByQuery
        }
        val discoveryStatus = when {
            loadedByQuery -> DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.SAF_TREE,
                completeness = DiscoveryCompleteness.COMPLETE,
            )
            else -> DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.SAF_TREE,
                completeness = DiscoveryCompleteness.PARTIAL,
                detail = buildString {
                    append(
                        queryError?.message.orEmpty()
                            .ifBlank { "DocumentsContract query failed" },
                    )
                    if (queryError is SafIncompleteCursorException) {
                        append("; DocumentFile fallback skipped for incomplete provider cursor")
                    } else if (allowDocumentFileFallback) {
                        append("; DocumentFile fallback ")
                        append(if (fallbackComplete) "used" else "incomplete")
                    } else {
                        append("; automatic observation fallback disabled")
                    }
                    append(" (never deletion-authoritative)")
                },
            )
        }
        val lyricsByAudioKey = lyricFiles.groupBy { lyricsKey(it.folderPath, it.baseName) }
        val audioKeys = files.mapTo(linkedSetOf()) { entry ->
            lyricsKey(entry.folderPath, entry.name.substringBeforeLast('.').trim())
        }
        val matchedLyrics = lyricFiles.filter { lyricsKey(it.folderPath, it.baseName) in audioKeys }
        val drafts = mutableListOf<TrackDraft>()
        val scannedAt = System.currentTimeMillis()
        for (entry in files) {
            val uri = entry.uri
            val name = entry.name
            val ext = name.substringAfterLast('.', "").lowercase()
            val mime = entry.mimeType.ifBlank {
                when (ext) {
                    "flac" -> "audio/flac"
                    "m4a", "alac" -> "audio/mp4"
                    "dsf", "dff", "dsdiff" -> DsdSupport.mimeForExtension(ext)
                    "mp3" -> "audio/mpeg"
                    "ogg", "opus" -> "audio/ogg"
                    "wav" -> "audio/wav"
                    else -> "audio/*"
                }
            }
            if (!mime.startsWith("audio/") && ext !in audioExtensions) continue

            val title = name.substringBeforeLast('.').ifBlank { name }
            val externalLyricsRefs = lyricsByAudioKey[lyricsKey(entry.folderPath, title)].orEmpty()
            val typedExternalLyricsRefs = externalLyricsRefs.toExternalLyricsRefs()
            val externalLyricsUris = typedExternalLyricsRefs.externalLyricsUris()
            if (externalLyricsUris.isNotEmpty()) {
            }
            val size = entry.sizeBytes
            val modifiedMs = entry.lastModifiedMs.coerceAtLeast(0L)
            val filePath = buildString {
                if (entry.folderPath.isNotBlank()) {
                    append(entry.folderPath.trimEnd('/'))
                    append('/')
                }
                append(name)
            }
            drafts += TrackDraft(
                mediaStoreId = 0L,
                title = title,
                artist = MetadataSentinels.PERSISTED_UNKNOWN_ARTIST,
                album = MetadataSentinels.PERSISTED_UNKNOWN_ALBUM,
                albumId = 0L,
                durationSec = 0,
                mimeType = mime,
                displayName = name,
                sizeBytes = size,
                bitrateBpsFromStore = 0,
                mediaUri = uri.toString(),
                coverColorArgb = CoverColorExtractor.FALLBACK_ARGB,
                folderPath = entry.folderPath,
                filePath = filePath,
                dateAddedMs = scannedAt,
                dateModifiedMs = modifiedMs,
                externalLyricsParent = null,
                externalLyricsUris = externalLyricsUris,
                externalLrcUris = typedExternalLyricsRefs.externalLyricsUris("lrc"),
                externalTtmlUris = typedExternalLyricsRefs.externalLyricsUris("ttml"),
                externalLyricsSignature = typedExternalLyricsRefs.externalLyricsSignature(),
            )
        }

        return LoadedFolderFiles(
            drafts = drafts,
            videoCovers = videoCovers,
            discoveryReport = DiscoveryReport.of(discoveryStatus),
        )
    }

    private data class LoadedFolderFiles(
        val drafts: List<TrackDraft>,
        val videoCovers: List<VideoCoverFile>,
        val discoveryReport: DiscoveryReport,
    )

    private data class DiscoveryQueryCounter(
        var directQueryCount: Int = 0,
        var fallbackListingCount: Int = 0,
    )

    private data class SafDocumentRow(
        val documentId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    private class SafProviderQueryLaneBusyException(
        uri: Uri,
    ) : IllegalStateException(
        "AUTO SAF provider query lane busy; prior provider query still running: $uri",
    )

    private class SafIncompleteCursorException(
        message: String,
    ) : java.io.IOException(message)

    private class SafAutoQuerySession(
        context: Context,
        authority: String?,
    ) : Closeable {
        private val resolver = context.contentResolver
        private val executor = if (authority == SYSTEM_EXTERNAL_STORAGE_AUTHORITY) {
            systemExternalStorageQueryExecutor
        } else {
            autoProviderQueryExecutor
        }

        suspend fun queryChildren(
            uri: Uri,
            projection: Array<String>,
        ): List<SafDocumentRow> = queryOnWorker(uri, projection)

        suspend fun queryDocumentExists(uri: Uri): Boolean =
            queryOnWorker(
                uri = uri,
                projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
            ).isNotEmpty()

        private suspend fun queryOnWorker(
            uri: Uri,
            projection: Array<String>,
        ): List<SafDocumentRow> = suspendCancellableCoroutine { continuation ->
            val cancellationSignal = CancellationSignal()
            val futureRef = AtomicReference<Future<*>?>()
            continuation.invokeOnCancellation {
                cancellationSignal.cancel()
                futureRef.get()?.let { future ->
                    future.cancel(true)
                    (future as? Runnable)?.let(executor::remove)
                }
            }
            val future = try {
                executor.submit {
                    try {
                        val rows = resolver.query(
                            uri,
                            projection,
                            null,
                            null,
                            null,
                            cancellationSignal,
                        )?.use { cursor ->
                            FolderScanner.readSafDocumentRows(cursor)
                        } ?: error("Cannot query SAF children: $uri")
                        if (continuation.isActive) {
                            runCatching { continuation.resume(rows) }
                        }
                    } catch (error: Throwable) {
                        if (continuation.isActive) {
                            runCatching { continuation.resumeWithException(error) }
                        }
                    }
                }
            } catch (_: RejectedExecutionException) {
                if (continuation.isActive) {
                    runCatching {
                        continuation.resumeWithException(
                            SafProviderQueryLaneBusyException(uri),
                        )
                    }
                }
                return@suspendCancellableCoroutine
            }
            futureRef.set(future)
            if (!continuation.isActive) {
                cancellationSignal.cancel()
                future.cancel(true)
                (future as? Runnable)?.let(executor::remove)
            }
        }

        override fun close() {
            // Executors are process-wide and bounded. Individual in-flight/queued work is cancelled
            // through its Future + CancellationSignal; shutting a shared lane here could let a later
            // observation create a parallel lane while an uncooperative provider call is still alive.
        }
    }

    private fun queryChildRowsSync(
        context: Context,
        uri: Uri,
        projection: Array<String>,
    ): List<SafDocumentRow> =
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            readSafDocumentRows(cursor)
        } ?: error("Cannot query SAF children: $uri")

    private fun readSafDocumentRows(
        cursor: android.database.Cursor,
    ): List<SafDocumentRow> {
        val extras = cursor.extras
        if (extras != null) {
            if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) {
                throw SafIncompleteCursorException("SAF provider cursor still loading (EXTRA_LOADING)")
            }
            val providerError = extras.getString(DocumentsContract.EXTRA_ERROR)
                ?.takeIf(String::isNotBlank)
            if (providerError != null) {
                throw SafIncompleteCursorException("SAF provider cursor error: $providerError")
            }
        }
        val documentIdCol = cursor.getColumnIndexOrThrow(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        )
        val nameCol = cursor.getColumnIndexOrThrow(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modifiedCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val rows = ArrayList<SafDocumentRow>(cursor.count.coerceAtLeast(0))
        while (cursor.moveToNext()) {
            val documentId = cursor.getString(documentIdCol) ?: continue
            val name = cursor.getString(nameCol) ?: continue
            rows += SafDocumentRow(
                documentId = documentId,
                name = name,
                mimeType = cursor.getStringOrEmpty(mimeCol),
                sizeBytes = cursor.getLongOrZero(sizeCol),
                lastModifiedMs = cursor.getLongOrZero(modifiedCol),
            )
        }
        return rows
    }

    private data class AudioFileEntry(
        val uri: Uri,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val folderPath: String,
    )

    private data class LyricFileEntry(
        val uri: Uri,
        val folderPath: String,
        val baseName: String,
        val extension: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    private data class PendingSafDirectory(
        val documentId: String,
        val parentPath: String,
    )

    /**
     * Breadth-first AUTO discovery for Android's built-in ExternalStorageProvider. Query submission
     * is bounded to one batch of [SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM] directories at a time.
     * awaitAll preserves batch order, and rows are merged in that same order so publication input
     * remains deterministic even though Binder calls complete concurrently.
     */
    private suspend fun collectLibraryFilesParallel(
        treeUri: Uri,
        rootDocumentId: String,
        options: ScanOptions,
        audioOut: MutableList<AudioFileEntry>,
        lyricOut: MutableList<LyricFileEntry>,
        videoOut: MutableList<VideoCoverFile>,
        discoveryQueries: DiscoveryQueryCounter?,
        querySession: SafAutoQuerySession,
        initialParentPath: String = "",
    ) {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        var frontier = listOf(PendingSafDirectory(rootDocumentId, initialParentPath))
        while (frontier.isNotEmpty()) {
            val nextFrontier = mutableListOf<PendingSafDirectory>()
            frontier.chunked(SYSTEM_EXTERNAL_STORAGE_QUERY_PARALLELISM).forEach { chunk ->
                discoveryQueries?.let { it.directQueryCount += chunk.size }
                val queried = coroutineScope {
                    chunk.map { pending ->
                        async {
                            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                                treeUri,
                                pending.documentId,
                            )
                            pending to querySession.queryChildren(childrenUri, projection)
                        }
                    }.awaitAll()
                }
                queried.forEach { (pending, rows) ->
                    rows.forEach { row ->
                        val isDirectory = row.mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                        if (shouldIgnoreSafArtifact(row.name, isDirectory)) return@forEach
                        if (isDirectory) {
                            val nextPath = if (pending.parentPath.isEmpty()) {
                                row.name
                            } else {
                                "${pending.parentPath}/${row.name}"
                            }
                            if (!ExcludedScanDirectories.isExcluded(nextPath, options.excludedDirectories)) {
                                nextFrontier += PendingSafDirectory(row.documentId, nextPath)
                            }
                        } else {
                            collectFileEntry(
                                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, row.documentId),
                                name = row.name,
                                mime = row.mimeType,
                                size = row.sizeBytes,
                                lastModified = row.lastModifiedMs,
                                folderPath = pending.parentPath,
                                audioOut = audioOut,
                                lyricOut = lyricOut,
                                videoOut = videoOut,
                            )
                        }
                    }
                }
            }
            frontier = nextFrontier
        }
    }

    private suspend fun collectLibraryFiles(
        context: Context,
        treeUri: Uri,
        documentId: String,
        parentPath: String,
        options: ScanOptions,
        audioOut: MutableList<AudioFileEntry>,
        lyricOut: MutableList<LyricFileEntry>,
        videoOut: MutableList<VideoCoverFile>,
        discoveryQueries: DiscoveryQueryCounter? = null,
        querySession: SafAutoQuerySession? = null,
    ) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        discoveryQueries?.let { it.directQueryCount += 1 }
        val rows = if (querySession != null) {
            querySession.queryChildren(childrenUri, projection)
        } else {
            queryChildRowsSync(context, childrenUri, projection)
        }
        for (row in rows) {
            val childDocumentId = row.documentId
            val name = row.name
            val mime = row.mimeType
            val isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
            if (shouldIgnoreSafArtifact(name, isDirectory)) continue
            val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocumentId)
            if (isDirectory) {
                val nextPath = if (parentPath.isEmpty()) name else "$parentPath/$name"
                if (!ExcludedScanDirectories.isExcluded(nextPath, options.excludedDirectories)) {
                    collectLibraryFiles(
                        context = context,
                        treeUri = treeUri,
                        documentId = childDocumentId,
                        parentPath = nextPath,
                        options = options,
                        audioOut = audioOut,
                        lyricOut = lyricOut,
                        videoOut = videoOut,
                        discoveryQueries = discoveryQueries,
                        querySession = querySession,
                    )
                }
            } else {
                collectFileEntry(
                    uri = childUri,
                    name = name,
                    mime = mime,
                    size = row.sizeBytes,
                    lastModified = row.lastModifiedMs,
                    folderPath = parentPath,
                    audioOut = audioOut,
                    lyricOut = lyricOut,
                    videoOut = videoOut,
                )
            }
        }
    }

    private fun collectLibraryFilesFallback(
        dir: DocumentFile,
        parentPath: String,
        options: ScanOptions,
        audioOut: MutableList<AudioFileEntry>,
        lyricOut: MutableList<LyricFileEntry>,
        videoOut: MutableList<VideoCoverFile>,
        discoveryQueries: DiscoveryQueryCounter? = null,
    ): Boolean {
        discoveryQueries?.let { it.fallbackListingCount += 1 }
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return false
        var complete = true
        for (child in children) {
            val name = child.name ?: continue
            val isDirectory = child.isDirectory
            if (shouldIgnoreSafArtifact(name, isDirectory)) continue
            if (isDirectory) {
                val nextPath = if (parentPath.isEmpty()) name else "$parentPath/$name"
                if (!ExcludedScanDirectories.isExcluded(nextPath, options.excludedDirectories)) {
                    if (!collectLibraryFilesFallback(
                            child,
                            nextPath,
                            options,
                            audioOut,
                            lyricOut,
                            videoOut,
                            discoveryQueries,
                        )
                    ) {
                        complete = false
                    }
                }
            } else if (child.isFile) {
                collectFileEntry(
                    uri = child.uri,
                    name = name,
                    mime = child.type.orEmpty(),
                    size = child.length(),
                    lastModified = child.lastModified(),
                    folderPath = parentPath,
                    audioOut = audioOut,
                    lyricOut = lyricOut,
                    videoOut = videoOut,
                )
            }
        }
        return complete
    }

    private fun collectFileEntry(
        uri: Uri,
        name: String,
        mime: String,
        size: Long,
        lastModified: Long,
        folderPath: String,
        audioOut: MutableList<AudioFileEntry>,
        lyricOut: MutableList<LyricFileEntry>,
        videoOut: MutableList<VideoCoverFile>,
    ) {
        if (shouldIgnoreSafArtifact(name, isDirectory = false)) return
        val ext = name.substringAfterLast('.', "").lowercase()
        when {
            ext == "mp4" -> {
                val baseName = name.substringBeforeLast('.')
                if (baseName.isNotBlank()) {
                    videoOut += VideoCoverFile(
                        uri = uri.toString(),
                        folderPath = folderPath,
                        baseName = baseName,
                        sizeBytes = size,
                        lastModifiedMs = lastModified,
                    )
                }
            }
            mime.startsWith("audio/") || ext in audioExtensions -> {
                audioOut += AudioFileEntry(
                    uri = uri,
                    name = name,
                    mimeType = mime,
                    sizeBytes = size,
                    lastModifiedMs = lastModified,
                    folderPath = folderPath,
                )
            }
            ext == "lrc" || ext == "ttml" -> {
                val baseName = name.substringBeforeLast('.').trim()
                if (baseName.isNotEmpty()) {
                    lyricOut += LyricFileEntry(
                        uri = uri,
                        folderPath = folderPath,
                        baseName = baseName,
                        extension = ext,
                        sizeBytes = size,
                        lastModifiedMs = lastModified,
                    )
                }
            }
        }
    }

    private fun List<LyricFileEntry>.toExternalLyricsRefs(): List<ExternalLyricsRef> =
        map { entry ->
            ExternalLyricsRef(
                uri = entry.uri.toString(),
                sizeBytes = entry.sizeBytes,
                dateModifiedMs = entry.lastModifiedMs,
                extension = entry.extension,
            )
        }

    private fun android.database.Cursor.getStringOrEmpty(columnIndex: Int): String =
        if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex).orEmpty() else ""

    private fun android.database.Cursor.getLongOrZero(columnIndex: Int): Long =
        if (columnIndex >= 0 && !isNull(columnIndex)) getLong(columnIndex) else 0L

    private fun lyricsKey(folderPath: String, baseName: String): String =
        "${folderPath.trim('/').lowercase()}\u0001${baseName.trim().lowercase()}"

}

private fun List<ScannedSong>.filterForDuration(options: ScanOptions): List<ScannedSong> =
    if (options.minDurationMs <= 0) this else filter { scanned ->
        scanned.song.durationSec == 0 || scanned.song.durationSec * 1000L >= options.minDurationMs
    }
