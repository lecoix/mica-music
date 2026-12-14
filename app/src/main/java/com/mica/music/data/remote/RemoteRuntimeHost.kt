package com.mica.music.data.remote

/**
 * Process-scoped remote runtime bundle exposed through [RemoteRuntimeHost] so `com.mica.music.data`
 * workers and content providers never depend upward on the root `MicaApp` class.
 */
class RemoteRuntimeServices internal constructor(
    internal val catalogRepository: RemoteCatalogRepository,
    internal val credentialStore: SecureRemoteCredentialStore,
    internal val sourceManager: RemoteSourceManager,
)

/** Narrow Application host contract for `com.mica.music.data.remote` Android entry points. */
interface RemoteRuntimeHost {
    val remoteRuntimeServices: RemoteRuntimeServices
}
