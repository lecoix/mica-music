package com.mica.music.media

import android.os.Bundle
import androidx.media3.session.SessionCommand
import java.security.MessageDigest

internal data class PlaybackShuffleRequest(
    val enabled: Boolean,
    val seed: Long?,
    val playbackIndices: List<Int>? = null,
    val sourceIndices: List<Int>? = null,
    val physicalFingerprint: String? = null,
    val requestId: Long = 0L,
)

internal object PlaybackShuffleSessionCommand {
    const val ACTION = "com.mica.music.action.SET_APP_SHUFFLE"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SEED = "seed"
    private const val KEY_HAS_SEED = "has_seed"
    private const val KEY_ORDER = "order"
    private const val KEY_SOURCE = "source"
    private const val KEY_FINGERPRINT = "physical_fingerprint"
    private const val KEY_REQUEST = "request"
    const val KEY_QUERY = "query"
    // Production callers inject InProcessPlaybackBridge.orderRequests; these methods delegate to the
    // process default gate for standalone unit tests.
    fun invalidateRequests(): Long = InProcessPlaybackBridge.processDefault.orderRequests.invalidateRequests()
    fun isCurrent(requestId: Long): Boolean = InProcessPlaybackBridge.processDefault.orderRequests.isCurrent(requestId)

    val command: SessionCommand
        get() = SessionCommand(ACTION, Bundle.EMPTY)

    fun encode(enabled: Boolean, seed: Long?): Bundle = Bundle().apply {
        putBoolean(KEY_ENABLED, enabled)
        putBoolean(KEY_HAS_SEED, seed != null)
        if (seed != null) putLong(KEY_SEED, seed)
    }

    private val HEX_DIGITS = "0123456789abcdef".toCharArray()

    fun fingerprint(ids: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val lengthBytes = ByteArray(4)
        ids.forEach { id ->
            val bytes = id.toByteArray(Charsets.UTF_8)
            val size = bytes.size
            lengthBytes[0] = (size ushr 24).toByte()
            lengthBytes[1] = (size ushr 16).toByte()
            lengthBytes[2] = (size ushr 8).toByte()
            lengthBytes[3] = size.toByte()
            digest.update(lengthBytes)
            digest.update(bytes)
        }
        val hash = digest.digest()
        val hex = CharArray(hash.size * 2)
        for (i in hash.indices) {
            val value = hash[i].toInt() and 0xFF
            hex[i * 2] = HEX_DIGITS[value ushr 4]
            hex[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(hex)
    }

    fun encodeOrder(
        physicalIds: List<String>, playbackIds: List<String>, sourceIds: List<String>,
        enabled: Boolean, requestId: Long,
    ): Bundle? {
        val indices = physicalIds.withIndex().associate { it.value to it.index }
        if (indices.size != physicalIds.size || playbackIds.size != physicalIds.size ||
            sourceIds.size != physicalIds.size || playbackIds.toSet() != indices.keys ||
            sourceIds.toSet() != indices.keys) return null
        return encode(enabled, null).apply {
            putIntArray(KEY_ORDER, playbackIds.map(indices::getValue).toIntArray())
            putIntArray(KEY_SOURCE, sourceIds.map(indices::getValue).toIntArray())
            putString(KEY_FINGERPRINT, fingerprint(physicalIds))
            putLong(KEY_REQUEST, requestId)
        }
    }

    fun decode(command: SessionCommand, args: Bundle): PlaybackShuffleRequest? {
        if (command.customAction != ACTION) return null
        val enabled = args.getBoolean(KEY_ENABLED, false)
        val seed = args.getLong(KEY_SEED).takeIf { args.getBoolean(KEY_HAS_SEED, false) }
        val order = args.getIntArray(KEY_ORDER)?.toList()
        val source = args.getIntArray(KEY_SOURCE)?.toList()
        if (order != null) {
            if (source == null || order.size != source.size ||
                order.toSet() != order.indices.toSet() || source.toSet() != order.indices.toSet() ||
                args.getString(KEY_FINGERPRINT) == null) return null
        } else if (enabled && seed == null) return null
        return PlaybackShuffleRequest(enabled, seed, order, source,
            args.getString(KEY_FINGERPRINT), args.getLong(KEY_REQUEST))
    }
}
