package eu.kanade.tachiyomi.data.api

import android.content.Context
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
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.history.manga.interactor.GetMangaHistory
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.source.manga.service.MangaSourceManager
import java.net.Inet4Address
import java.net.NetworkInterface

class LocalApiServerManager(
    private val context: Context,
    private val preferences: LocalApiPreferences,
    private val getLibraryManga: GetLibraryManga,
    private val getManga: GetManga,
    private val getMangaCategories: GetMangaCategories,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getMangaHistory: GetMangaHistory,
    private val getMangaExtensionRepo: GetMangaExtensionRepo,
    private val mangaSourceManager: MangaSourceManager,
    private val getReadLists: tachiyomi.domain.readlist.interactor.GetReadLists,
    private val createReadList: tachiyomi.domain.readlist.interactor.CreateReadList,
    private val addMangasToReadList: tachiyomi.domain.readlist.interactor.AddMangasToReadList,
    private val removeMangaFromReadList: tachiyomi.domain.readlist.interactor.RemoveMangaFromReadList,
    private val reorderReadListItems: tachiyomi.domain.readlist.interactor.ReorderReadListItems,
    private val updateReadList: tachiyomi.domain.readlist.interactor.UpdateReadList,
    private val deleteReadList: tachiyomi.domain.readlist.interactor.DeleteReadList,
    private val setMangaCategories: tachiyomi.domain.category.manga.interactor.SetMangaCategories,
) {
    private var server: LocalApiServer? = null
    private var activePort: Int? = null
    private var foregroundServiceActive = false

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
                        preferences.ensureAuthToken()
                        val startedService = LocalApiForegroundService.start(context)
                        foregroundServiceActive = startedService
                        if (!startedService) {
                            // Cold-started in background: defer FGS until app enters foreground
                            _lastError.value = null
                        } else if (server?.isAlive == true && activePort != port) {
                            ensureStarted(port)
                        }
                    } else {
                        foregroundServiceActive = false
                        LocalApiForegroundService.stop(context)
                        stop()
                    }
                }
            }
            .launchIn(scope)
    }

    fun onAppForegrounded() {
        if (preferences.enabled().get() && (!foregroundServiceActive || !_isRunning.value)) {
            preferences.ensureAuthToken()
            foregroundServiceActive = LocalApiForegroundService.start(context)
        }
    }

    @Synchronized
    fun ensureStarted(port: Int) {
        preferences.ensureAuthToken()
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
                allowWriteProvider = { preferences.allowWrite().get() },
                getLibraryManga = getLibraryManga,
                getManga = getManga,
                getMangaCategories = getMangaCategories,
                getChaptersByMangaId = getChaptersByMangaId,
                getMangaHistory = getMangaHistory,
                getMangaExtensionRepo = getMangaExtensionRepo,
                mangaSourceManager = mangaSourceManager,
                getReadLists = getReadLists,
                createReadList = createReadList,
                addMangasToReadList = addMangasToReadList,
                removeMangaFromReadList = removeMangaFromReadList,
                reorderReadListItems = reorderReadListItems,
                updateReadList = updateReadList,
                deleteReadList = deleteReadList,
                setMangaCategories = setMangaCategories,
            )
            newServer.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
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
            _lastError.value = null
        }
    }

    fun getDeviceIpAddresses(): List<String> {
        return try {
            val addresses = NetworkInterface.getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
                .filter { it.isNotBlank() }
                .distinct()

            val preferred = addresses.filter { isLanOrTailscaleIp(it) }
            if (preferred.isNotEmpty()) preferred else addresses
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun isLanOrTailscaleIp(ip: String): Boolean {
        val parts = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return when {
            parts[0] == 192 && parts[1] == 168 -> true
            parts[0] == 10 -> true
            parts[0] == 172 && parts[1] in 16..31 -> true
            parts[0] == 100 && parts[1] in 64..127 -> true // Tailscale CGNAT range
            else -> false
        }
    }
}
