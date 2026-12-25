package eu.kanade.tachiyomi.data.api

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.history.manga.interactor.GetMangaHistory
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.source.manga.service.MangaSourceManager
import java.net.Inet4Address
import java.net.NetworkInterface

class LocalApiServerManager(
    private val preferences: LocalApiPreferences,
    private val getLibraryManga: GetLibraryManga,
    private val getMangaCategories: GetMangaCategories,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getMangaHistory: GetMangaHistory,
    private val getMangaExtensionRepo: GetMangaExtensionRepo,
    private val mangaSourceManager: MangaSourceManager,
) {
    private var server: LocalApiServer? = null
    private var activePort: Int? = null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun startObserving(scope: CoroutineScope) {
        combine(
            preferences.enabled().changes(),
            preferences.port().changes(),
        ) { enabled, _ ->
            enabled to preferences.parsedPort()
        }
            .onEach { (enabled, port) ->
                withContext(Dispatchers.IO) {
                    if (enabled) {
                        ensureStarted(port)
                    } else {
                        stop()
                    }
                }
            }
            .launchIn(scope)
    }

    @Synchronized
    fun ensureStarted(port: Int) {
        if (server?.isAlive == true && activePort == port) {
            _isRunning.value = true
            _lastError.value = null
            return
        }
        stop()
        try {
            val newServer = LocalApiServer(
                portNumber = port,
                authTokenProvider = { preferences.authToken().get() },
                getLibraryManga = getLibraryManga,
                getMangaCategories = getMangaCategories,
                getChaptersByMangaId = getChaptersByMangaId,
                getMangaHistory = getMangaHistory,
                getMangaExtensionRepo = getMangaExtensionRepo,
                mangaSourceManager = mangaSourceManager,
            )
            newServer.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            server = newServer
            activePort = port
            _isRunning.value = true
            _lastError.value = null
            logcat(LogPriority.INFO) { "LocalApiServer started on port $port" }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to start LocalApiServer on port $port" }
            _isRunning.value = false
            _lastError.value = e.message ?: "Failed to start server"
        }
    }

    @Synchronized
    fun stop() {
        try {
            server?.stop()
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Error stopping LocalApiServer" }
        } finally {
            server = null
            activePort = null
            _isRunning.value = false
        }
    }

    fun getDeviceIpAddresses(): List<String> {
        return try {
            NetworkInterface.getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress ?: "" }
                .filter { it.isNotBlank() }
                .distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
