package dev.ferro.commander

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class RemoteLogin(val saved: RemoteProfile?, val destination: Location?) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    fun cancel() = job?.cancel()

    fun connect(
        scope: CoroutineScope,
        profiles: List<RemoteProfile>,
        password: CharArray,
        settings: () -> RemoteProfile,
        mount: (SmbStorage) -> Unit,
    ) {
        if (busy) return
        busy = true
        error = null
        job = scope.launch {
            var pending: SmbStorage? = null
            try {
                val profile = settings()
                if (profiles.any { it.id != profile.id && it.sameShare(profile) }) {
                    throw StorageError("已有這個共享，請從儲存位置選取或編輯原連線")
                }
                val storage = withContext(Dispatchers.IO) {
                    SmbStorage.connect(profile, password).also {
                        pending = it
                        ensureActive()
                        // Check browsing rights before persisting the profile or changing panes.
                        it.list(it.root)
                    }
                }
                mount(storage)
                pending = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
            } finally {
                password.fill('\u0000')
                pending?.closeAsync()
                busy = false
            }
        }
    }
}

internal fun SmbStorage.closeAsync() {
    Dispatchers.IO.asExecutor().execute { close() }
}

/** Only explicitly enumerated non-secret fields go into private app preferences. */
class RemoteProfiles(private val prefs: SharedPreferences) {
    var saved by mutableStateOf(load())
        private set

    private fun load(): List<RemoteProfile> {
        val array = runCatching { JSONArray(prefs.getString("shares", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            runCatching {
                val data = array.getJSONObject(index)
                RemoteProfile(host = data.getString("host"), share = data.getString("share"),
                    port = data.getInt("port"), username = data.getString("username"),
                    domain = data.getString("domain"), guest = data.getBoolean("guest"),
                    name = data.getString("name"), id = data.getString("id"))
            }.getOrNull()
        }.distinctBy { it.id }
    }

    operator fun get(id: String) = saved.find { it.id == id }

    fun update(id: String, profile: RemoteProfile?) {
        saved = saved.filterNot { it.id == id } + listOfNotNull(profile)
        val array = JSONArray()
        for (item in saved) {
            array.put(JSONObject().put("id", item.id).put("name", item.name)
                .put("host", item.host).put("port", item.port).put("share", item.share)
                .put("guest", item.guest).put("username", item.username).put("domain", item.domain))
        }
        prefs.edit { putString("shares", array.toString()) }
    }
}
