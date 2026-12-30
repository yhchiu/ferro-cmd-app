package dev.ferro.commander

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class RemoteLogin(val saved: RemoteProfile?, val destination: Location?, val protocol: Protocol) {
    var challenge by mutableStateOf<RemoteProfile?>(null)
        private set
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
        mount: (RemoteStorage) -> Unit,
    ) {
        if (busy) return
        busy = true
        error = null
        challenge = null
        job = scope.launch {
            var pending: RemoteStorage? = null
            var attempted: RemoteProfile? = null
            try {
                val profile = settings()
                attempted = profile
                if (profiles.any { it.id != profile.id && it.sameShare(profile) }) {
                    throw StorageError("已有這個位置，請選取或編輯原連線")
                }
                val known = profiles.find {
                    it.protocol == Protocol.SFTP && it.host.equals(profile.host, true) && it.port == profile.port
                }
                val storage = withContext(Dispatchers.IO) {
                    when (protocol) {
                        Protocol.SMB -> SmbStorage.connect(profile, password)
                        Protocol.FTP -> FtpStorage.connect(profile, password)
                        Protocol.NFS -> NfsStorage.connect(profile)
                        Protocol.SFTP -> SftpStorage.connect(
                            if (known == null) profile else profile.copy(hostKey = known.hostKey), password
                        )
                    }.also {
                        pending = it
                        ensureActive()
                        // Check browsing rights before persisting the profile or changing panes.
                        it.checkAccess()
                    }
                }
                mount(storage)
                pending = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostKeyRequired) {
                challenge = attempted?.copy(hostKey = e.fingerprint)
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

internal fun RemoteStorage.closeAsync() {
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
                    protocol = Protocol.valueOf(data.optString("protocol", "SMB")),
                    uid = data.optInt("uid", 1000), gid = data.optInt("gid", 1000),
                    mountPort = data.optInt("mountPort"), hostKey = data.optString("hostKey"),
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
                .put("protocol", item.protocol.name).put("hostKey", item.hostKey)
                .put("uid", item.uid).put("gid", item.gid).put("mountPort", item.mountPort)
                .put("host", item.host).put("port", item.port).put("share", item.share)
                .put("guest", item.guest).put("username", item.username).put("domain", item.domain))
        }
        prefs.edit { putString("shares", array.toString()) }
    }
}
