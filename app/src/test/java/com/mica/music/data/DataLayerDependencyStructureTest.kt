package com.mica.music.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class DataLayerDependencyStructureTest {
    @Test
    fun dataLayerDoesNotImportPlaybackOrMediaImplementationPackages() {
        val dataRoot = File(findMainSourceRoot(), "com/mica/music/data")
        val forbiddenImport = Regex("^import com\\.mica\\.music\\.(media|playback)\\.")
        val violations = dataRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbiddenImport::containsMatchIn)
                    .map { line -> "${file.relativeTo(dataRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "data layer must not depend upward on media/playback implementations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun mediaLayerDoesNotImportPlaybackOrUiPackages() {
        val mediaRoot = File(findMainSourceRoot(), "com/mica/music/media")
        val forbiddenImport = Regex("^import com\\.mica\\.music\\.(playback|ui|widget)\\.")
        val violations = mediaRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbiddenImport::containsMatchIn)
                    .map { line -> "${file.relativeTo(mediaRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "media layer must not depend upward on playback/ui/widget application code:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun audioLayerDoesNotImportMediaPlaybackUiOrWidgetPackages() {
        val audioRoot = File(findMainSourceRoot(), "com/mica/music/audio")
        val forbiddenImport = Regex("^import com\\.mica\\.music\\.(data|audiofx|actions|media|playback|ui|widget)\\.")
        val violations = audioRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbiddenImport::containsMatchIn)
                    .map { line -> "${file.relativeTo(audioRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "audio DSP/model layer must remain a leaf package without importing data/audiofx/media/playback/ui/widget:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun utilLayerDoesNotImportUiPlaybackMediaOrWidgetPackages() {
        val utilRoot = File(findMainSourceRoot(), "com/mica/music/util")
        val forbiddenImport = Regex("^import com\\.mica\\.music\\.(data|actions|audiofx|ui|playback|media|widget)\\.")
        val violations = utilRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbiddenImport::containsMatchIn)
                    .map { line -> "${file.relativeTo(utilRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "util layer must remain a foundation leaf package without importing data/actions/audiofx/ui/playback/media/widget:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun uiLayerOnlyImportsApprovedMediaProjectionSurface() {
        val uiRoot = File(findMainSourceRoot(), "com/mica/music/ui")
        val mediaImport = Regex("^import com\\.mica\\.music\\.media\\.")
        val approved = setOf(
            "import com.mica.music.media.DesktopLyricsOverlayStateStore",
            "import com.mica.music.media.ExternalLyricsLine",
            "import com.mica.music.media.ExternalLyricsSurfaceState",
            "import com.mica.music.media.ExternalLyricsText",
            "import com.mica.music.media.forExternalDisplay",
        )
        val violations = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(mediaImport::containsMatchIn)
                    .filterNot(approved::contains)
                    .map { line -> "${file.relativeTo(uiRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()
        val actualApprovedImports = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap(File::readLines)
            .filter(approved::contains)
            .toSet()

        assertTrue(
            "UI may depend on media only through the approved external-lyrics projection surface:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
        assertTrue(
            "approved UI/media projection surface changed unexpectedly: $actualApprovedImports",
            actualApprovedImports == approved,
        )
    }

    @Test
    fun libraryStoreWritePrimitivesStayOwnedByPublicationAuthority() {
        val dataRoot = File(findMainSourceRoot(), "com/mica/music/data")
        val authorityPath = "library/LibraryPublicationAuthority.kt"
        val libraryFiles = sequenceOf(File(dataRoot, "MusicLibrary.kt")) +
            File(dataRoot, "library").walkTopDown().filter { it.isFile && it.extension == "kt" }
        val forbidden = listOf(
            "storeSyncMutex",
            "nextStoreRevision(",
            "isLatestStoreRevision(",
        )
        val violations = libraryFiles
            .filter { it.relativeTo(dataRoot).invariantSeparatorsPath != authorityPath }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter { line -> forbidden.any(line::contains) }
                    .map { line -> "${file.relativeTo(dataRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "library store write primitives must stay inside LibraryPublicationAuthority:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun musicLibraryFacadeDoesNotOwnBrowseOrLyricsHydrationState() {
        val dataRoot = File(findMainSourceRoot(), "com/mica/music/data")
        val facade = File(dataRoot, "MusicLibrary.kt").readText()
        val forbidden = listOf(
            "artistGroupCache",
            "albumGroupCache",
            "persistedBrowse",
            "searchIndex",
            "searchResultCache",
            "folderBrowseIndex",
            "musicFolderGroupCache",
            "SharedLyricsMemoryCache",
        )
        val violations = forbidden.filter(facade::contains)

        assertTrue(
            "MusicLibrary must remain a facade; browse/search state belongs to LibraryBrowseCoordinator and " +
                "lyrics hydration belongs to LibraryLyricsHydrator: $violations",
            violations.isEmpty(),
        )
    }

    @Test
    fun libraryGenerationsAndAuthorityRevisionsStayEncapsulatedInMusicLibraryBacking() {
        val dataRoot = File(findMainSourceRoot(), "com/mica/music/data")
        val ownerPath = "library/MusicLibraryBacking.kt"
        val forbiddenMutation = Regex(
            """(\+\+backing\.(scanGeneration|catalogRevision|shadowAuthorityRevision|presentationRevision|queueMetadataRevision|libraryChangeRevision))|""" +
                """(backing\.(scanGeneration|catalogRevision|shadowAuthorityRevision|presentationRevision|queueMetadataRevision|libraryChangeRevision|lastLibraryChangeSet|songIds)\s*(\+\+|--|[+\-]?=[^=]))""",
        )
        val violations = dataRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.relativeTo(dataRoot).invariantSeparatorsPath != ownerPath }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbiddenMutation::containsMatchIn)
                    .map { line -> "${file.relativeTo(dataRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "MusicLibraryBacking authority generations and revisions must only mutate through explicit transition methods:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun nonDataPackagesDoNotImportMicaDatabaseOrDaosDirectly() {
        val mainRoot = File(findMainSourceRoot(), "com/mica/music")
        val dataRoot = File(mainRoot, "data")
        val forbidden = Regex("""\b(MicaDatabase|\w+Dao)\b""")
        val violations = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filterNot { it.toPath().startsWith(dataRoot.toPath()) }
            .flatMap { file ->
                file.readLines().asSequence()
                    .filter(forbidden::containsMatchIn)
                    .map { line -> "${file.relativeTo(mainRoot).invariantSeparatorsPath}: $line" }
            }
            .toList()

        assertTrue(
            "Only com.mica.music.data may access MicaDatabase or Room DAOs directly:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun topLevelPackagesFormStrictAcyclicDependencyGraph() {
        val mainRoot = File(findMainSourceRoot(), "com/mica/music")
        val packageDirs = mainRoot.listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .associateBy { it.name }
        val importPattern = Regex("""^import\s+com\.mica\.music\.([a-zA-Z0-9_]+)\.""")

        val adjacency = LinkedHashMap<String, Set<String>>()
        packageDirs.toSortedMap().forEach { (pkg, dir) ->
            val deps = linkedSetOf<String>()
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.readLines().forEach { line ->
                        val target = importPattern.find(line)?.groupValues?.get(1)
                        if (target != null && target != pkg && target in packageDirs) {
                            deps += target
                        }
                    }
                }
            adjacency[pkg] = deps
        }

        // Kahn's topological sort: remaining nodes with non-zero in-degree form or depend on a cycle.
        val inDegree = adjacency.keys.associateWithTo(LinkedHashMap()) { 0 }
        val reverseEdges = adjacency.keys.associateWithTo(LinkedHashMap()) { mutableListOf<String>() }
        adjacency.forEach { (from, targets) ->
            targets.forEach { to ->
                inDegree[from] = inDegree.getValue(from) + 1
                reverseEdges.getValue(to) += from
            }
        }
        val queue = ArrayDeque(inDegree.filterValues { it == 0 }.keys)
        val ordered = mutableListOf<String>()
        while (queue.isNotEmpty()) {
            val leaf = queue.removeFirst()
            ordered += leaf
            reverseEdges.getValue(leaf).forEach { dependent ->
                val remaining = inDegree.getValue(dependent) - 1
                inDegree[dependent] = remaining
                if (remaining == 0) {
                    queue.addLast(dependent)
                }
            }
        }

        val cyclicPackages = inDegree.filterValues { it > 0 }.keys.sorted()
        val cyclicDetails = cyclicPackages.joinToString("\n") { pkg ->
            val cycleTargets = adjacency.getValue(pkg).filter { it in cyclicPackages }.sorted()
            "  $pkg -> ${cycleTargets.joinToString(", ")}"
        }
        assertTrue(
            "Top-level com.mica.music packages must form a strict acyclic DAG, but cycles remain:\n$cyclicDetails",
            cyclicPackages.isEmpty() && ordered.size == adjacency.size,
        )
    }

    @Test
    fun foundationAndDataPackagesDoNotImportRootApplicationClasses() {
        val mainRoot = File(findMainSourceRoot(), "com/mica/music")
        val decoupledPackages = listOf(
            "actions",
            "audio",
            "audiofx",
            "data",
            "diagnostics",
            "externallyrics",
            "imaging",
            "lyrics",
            "playback",
            "usb",
            "util",
        )
        val rootClassImport = Regex("""^import\s+com\.mica\.music\.([A-Z][a-zA-Z0-9_]*)\b""")
        val allowedGeneratedSymbols = setOf("BuildConfig", "R")
        val violations = decoupledPackages
            .map { pkg -> pkg to File(mainRoot, pkg) }
            .filter { (_, dir) -> dir.isDirectory }
            .flatMap { (_, dir) ->
                dir.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .flatMap { file ->
                        file.readLines().asSequence().mapNotNull { line ->
                            val symbol = rootClassImport.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
                            if (symbol in allowedGeneratedSymbols) null
                            else "${file.relativeTo(mainRoot).invariantSeparatorsPath}: $line"
                        }
                    }
            }

        assertTrue(
            "Foundation and data packages must not import root application classes (MicaApp, MicaMainActivity, etc.):\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    private fun findMainSourceRoot(): File {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        var current = File(userDir).absoluteFile
        repeat(8) {
            listOf(
                File(current, "app/src/main/java"),
                File(current, "src/main/java"),
            ).firstOrNull { File(it, "com/mica/music/data").isDirectory }?.let { return it }
            current = current.parentFile ?: return@repeat
        }
        error("Unable to locate app/src/main/java from ${System.getProperty("user.dir")}")
    }
}
