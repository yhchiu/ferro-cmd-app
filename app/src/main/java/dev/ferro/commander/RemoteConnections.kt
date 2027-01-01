package dev.ferro.commander

import android.content.SharedPreferences
import androidx.compose.runtime.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class RemoteLogin(val saved: RemoteProfile?, val destination: Location?, val protocol: Protocol) {
    var useKey by mutableStateOf(saved?.privateKeyLogin == true)
    var importError by mutableStateOf<UiText?>(null)
    var challenge by mutableStateOf<RemoteProfile?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    private var job: Job? = null

    fun cancel() = job?.cancel()

    internal fun connect(
        scope: CoroutineScope,
        profiles: RemoteProfiles,
        vault: CredentialStore,
        input: Credentials,
        remember: Remember,
        unlock: Unlock,
        settings: () -> RemoteProfile,
        reconcile: (String) -> Unit,
        mount: (RemoteStorage) -> Unit,
    ) {
        if (busy) return input.close()
        busy = true
        error = null
        challenge = null
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var pending: RemoteStorage? = null
            var attempted: RemoteProfile? = null
            try {
                val requested = settings()
                require(requested.protocol == protocol)
                val pin = profiles.saved.firstOrNull {
                    it.protocol == Protocol.SFTP && it.host.equals(requested.host, true) && it.port == requested.port
                }?.hostKey
                val profile = if (protocol == Protocol.SFTP && !pin.isNullOrBlank()) requested.copy(hostKey = pin) else requested
                attempted = profile
                if (profiles.saved.any { it.id != profile.id && it.sameShare(profile) }) {
                    throw StorageError(ErrorCode.REMOTE_DUPLICATE_LOCATION)
                }
                val previous = saved?.let { vault.options(it.id) } ?: Remember()
                val useKey = profile.privateKeyLogin
                val account = !profile.guest && protocol != Protocol.NFS
                val keep = when {
                    !account -> Remember()
                    useKey -> remember.copy(password = false)
                    else -> remember.copy(key = false, passphrase = false)
                }
                // Only an unchanged identity may request reuse. Empty arrays explicitly mean empty.
                val unchanged = saved?.copy(name = profile.name) == profile
                val reuse = if (unchanged && account) Remember(
                    password = !useKey && previous.password && input.password == null,
                    key = useKey && previous.key && input.key == null,
                    passphrase = useKey && previous.passphrase && input.passphrase == null,
                    locked = previous.locked,
                ) else Remember()
                if (reuse.any) vault.read(profile, unlock).use { old ->
                    if (reuse.password) input.password = checkNotNull(old.password).copyOf()
                    if (reuse.key) input.key = checkNotNull(old.key).copyOf()
                    if (reuse.passphrase) input.passphrase = checkNotNull(old.passphrase).copyOf()
                }
                if (useKey && input.key == null) throw StorageError(ErrorCode.SFTP_KEY_REQUIRED)
                val password = input.password ?: charArrayOf()
                val storage = withContext(Dispatchers.IO) {
                    when (protocol) {
                        Protocol.SMB -> SmbStorage.connect(profile, password.copyOf())
                        Protocol.FTP -> FtpStorage.connect(profile, password)
                        Protocol.NFS -> NfsStorage.connect(profile)
                        Protocol.SFTP -> if (useKey) {
                            SftpStorage.connectKey(profile, checkNotNull(input.key), input.passphrase ?: charArrayOf())
                        } else SftpStorage.connect(profile, password)
                    }.also {
                        pending = it
                        ensureActive()
                        // Check browsing rights before persisting the profile or changing panes.
                        it.checkAccess()
                    }
                }
                when {
                    keep.any && (previous != keep || reuse != keep) -> profiles.update(profile.id, profile) {
                        vault.save(profile, input, keep, unlock, it)
                    }
                    !keep.any && saved != null && protocol != Protocol.NFS -> profiles.update(profile.id, profile) {
                        vault.remove(profile.id, it)
                    }
                    else -> profiles.update(profile.id, profile)
                }
                ensureActive()
                mount(storage)
                pending = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostKeyRequired) {
                challenge = attempted?.copy(hostKey = e.fingerprint)
            } catch (e: Exception) {
                error = describeUiText(e)
            } finally {
                input.close()
                pending?.let {
                    it.closeAsync()
                    reconcile(it.id)
                }
                busy = false
            }
        }
    }
}

internal fun RemoteStorage.closeAsync() {
    Dispatchers.IO.asExecutor().execute { close() }
}

/** The profile JSON contains only explicitly enumerated non-secret fields. */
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
                    privateKeyLogin = data.optBoolean("privateKeyLogin"),
                    uid = data.optInt("uid", 1000), gid = data.optInt("gid", 1000),
                    mountPort = data.optInt("mountPort"), hostKey = data.optString("hostKey"),
                    port = data.getInt("port"), username = data.getString("username"),
                    domain = data.getString("domain"), guest = data.getBoolean("guest"),
                    name = data.getString("name"), id = data.getString("id"))
            }.getOrNull()
        }.distinctBy { it.id }
    }

    operator fun get(id: String) = saved.find { it.id == id }

    internal suspend fun update(
        id: String, profile: RemoteProfile?, store: (suspend (String) -> Unit)? = null,
    ) = changes.withLock {
        val next = load().filterNot { it.id == id } + listOfNotNull(profile)
        val array = JSONArray()
        for (item in next) {
            array.put(JSONObject().put("id", item.id).put("name", item.name)
                .put("protocol", item.protocol.name).put("hostKey", item.hostKey)
                .put("privateKeyLogin", item.privateKeyLogin)
                .put("uid", item.uid).put("gid", item.gid).put("mountPort", item.mountPort)
                .put("host", item.host).put("port", item.port).put("share", item.share)
                .put("guest", item.guest).put("username", item.username).put("domain", item.domain))
        }
        try {
            if (store == null) prefs.edit().putString("shares", array.toString()).apply()
            else store(array.toString())
        } finally {
            saved = load()
        }
    }

    private companion object {
        val changes = Mutex()
    }
}
