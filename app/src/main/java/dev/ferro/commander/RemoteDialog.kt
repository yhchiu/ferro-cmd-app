package dev.ferro.commander

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import java.io.InputStream

@Composable fun NetworkPlaces(vm: CommanderModel, close: () -> Unit) {
    HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(vertical = 6.dp))
    Text("網路", Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
        color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    vm.remotes.saved.forEach { profile ->
        key(profile.id) { SavedShare(profile, vm, close) }
    }
    for (protocol in listOf(Protocol.SMB, Protocol.SFTP, Protocol.FTP, Protocol.NFS)) {
        val hint = when (protocol) {
            Protocol.SMB -> "SMB 2 / 3  ·  NAS、Windows 共享資料夾"
            Protocol.SFTP -> "SSH 加密傳輸  ·  密碼或私鑰"
            Protocol.FTP -> "被動模式  ·  明文傳輸"
            Protocol.NFS -> "NFSv3  ·  TCP、UID 與 GID"
        }
        Choice(Icons.Rounded.AddCircleOutline, "新增 ${protocol.title} 連線", hint) {
            close()
            vm.showLogin(protocol = protocol)
        }
    }
}

@Composable private fun SavedShare(profile: RemoteProfile, vm: CommanderModel, close: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val session = vm.store.sources.find { it.id == profile.id } as? RemoteStorage
    val connected = session?.connected == true
    Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val status = if (connected) "已連線" else "未連線"
            val identity = when {
                profile.protocol == Protocol.NFS -> "UID ${profile.uid}"
                profile.guest -> "訪客"
                else -> profile.username
            }
            Choice(if (connected) Icons.Rounded.Dns else Icons.Rounded.Lan, profile.label,
                "${profile.protocol.name}  ·  $status  ·  $identity\n${profile.address}") {
                close()
                vm.navigate(Location(profile.id))
            }
        }
        Box {
            IconAction(Icons.Rounded.MoreVert, "管理連線 ${profile.label}") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("編輯登入資料") }, onClick = {
                    menu = false
                    close()
                    vm.showLogin(profile)
                })
                if (session != null) DropdownMenuItem(text = { Text("中斷連線") }, onClick = {
                    menu = false
                    vm.disconnect(profile.id)
                })
                if (profile.protocol != Protocol.NFS) DropdownMenuItem(text = { Text("清除已儲存的憑證") }, onClick = {
                    menu = false
                    vm.clearCredentials(profile.id)
                })
                DropdownMenuItem(text = { Text("移除連線", color = colors.error) }, onClick = {
                    menu = false
                    confirm = true
                })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("移除連線") },
        text = { Text("移除「${profile.label}」及相關憑證與書籤？伺服器上的檔案會保留。") },
        confirmButton = { TextButton({ confirm = false; vm.disconnect(profile.id, forget = true) }) { Text("移除", color = colors.error) } },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } }
    )
}

@Composable fun RemoteDialog(vm: CommanderModel, login: RemoteLogin) {
    val saved = login.saved
    val protocol = login.protocol
    val prefix = protocol.name.lowercase()
    val defaultPath = if (protocol == Protocol.FTP || protocol == Protocol.SFTP) "/" else ""
    var host by remember { mutableStateOf(saved?.host.orEmpty()) }
    var port by remember { mutableStateOf((saved?.port ?: protocol.defaultPort).toString()) }
    var share by remember { mutableStateOf(saved?.share ?: defaultPath) }
    var uid by remember { mutableStateOf((saved?.uid ?: 1000).toString()) }
    var gid by remember { mutableStateOf((saved?.gid ?: 1000).toString()) }
    var mountPort by remember { mutableStateOf(saved?.mountPort?.takeIf { it != 0 }?.toString().orEmpty()) }
    var name by remember { mutableStateOf(saved?.name.orEmpty()) }
    var username by remember { mutableStateOf(saved?.username.orEmpty()) }
    var domain by remember { mutableStateOf(saved?.domain.orEmpty()) }
    var guest by remember { mutableStateOf(saved?.guest == true) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val activity = checkNotNull(LocalActivity.current)
    val previous = remember { saved?.let { vm.credentials.options(it.id) } ?: Remember() }
    var keep by remember { mutableStateOf(previous) }
    val useKey = login.useKey
    var privateKey by remember { mutableStateOf<ByteArray?>(null) }
    var phrase by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            login.importError = null
            var read: ByteArray? = null
            try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    activity.contentResolver.openInputStream(uri)!!.use { read = readPrivateKey(it) }
                }
                privateKey?.fill(0)
                privateKey = read
                read = null
                phrase = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                login.importError = if (e is StorageError) e.message else "無法匯入私鑰，請重新選擇檔案"
            } finally {
                read?.fill(0)
                importing = false
            }
        }
    }
    DisposableEffect(login) {
        onDispose {
            if (privateKey != null || importing) {
                login.importError = "畫面已重建，請重新匯入私鑰"
            }
            privateKey?.fill(0)
            if (login.busy) login.cancel()
        }
    }
    val enabled = !login.busy && !importing
    val sameAccount = saved != null && !guest && saved.username == username.trim() &&
        saved.domain == domain.trim() && saved.privateKeyLogin == useKey
    val reusePassword = sameAccount && previous.password
    val reuseKey = sameAccount && previous.key && privateKey == null
    val reusePhrase = sameAccount && previous.passphrase && (privateKey == null || !previous.key)
    val input = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false)

    fun connect(settings: () -> RemoteProfile) {
        val inputValues = when {
            guest || protocol == Protocol.NFS -> Credentials()
            useKey -> Credentials(key = privateKey?.copyOf(),
                passphrase = phrase.takeUnless { reusePhrase && it.isEmpty() }?.toCharArray())
            else -> Credentials(password.takeUnless { reusePassword && it.isEmpty() }?.toCharArray())
        }
        vm.connect(inputValues, keep, activity::requestUnlock, settings)
    }

    fun submit() {
        connect {
            val path = share.trim().let { if (protocol == Protocol.SMB || it == "/") it else it.removeSuffix("/") }
            val profile = RemoteProfile(host = host.trim(), port = port.toIntOrNull() ?: 0, share = path,
                protocol = protocol, uid = uid.toIntOrNull() ?: -1, gid = gid.toIntOrNull() ?: -1,
                mountPort = if (mountPort.isBlank()) 0 else mountPort.toIntOrNull()?.takeIf { it > 0 } ?: -1,
                hostKey = saved?.hostKey.orEmpty(), privateKeyLogin = useKey,
                username = if (guest) "" else username.trim(), domain = if (guest) "" else domain.trim(),
                guest = guest, name = name.trim())
            if (saved == null) profile else profile.copy(id = saved.id)
        }
    }

    login.challenge?.let { target ->
        AlertDialog(
            onDismissRequest = vm::cancelLogin,
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text("確認 SFTP 主機指紋") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${target.host}:${target.port}", fontWeight = FontWeight.Bold)
                    SelectionContainer { Text(target.hostKey, color = colors.primary) }
                    Text("請向伺服器管理員核對 SHA-256 指紋。確認後才會進行登入驗證，成功登入後會記住此指紋。")
                }
            },
            confirmButton = { Button({ connect { target } }) { Text("信任並連線") } },
            dismissButton = { TextButton(vm::cancelLogin) { Text("取消") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = vm::cancelLogin,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Dns, null, tint = colors.primary)
                Text(if (saved == null) "新增 ${protocol.title} 連線" else "連線至 ${protocol.title}", fontSize = 20.sp,
                    fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (login.importError ?: login.error)?.let { Text(it, color = colors.error) }
                if (!enabled) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (protocol == Protocol.FTP) {
                        Text("FTP 帳號、密碼與檔案皆以明文傳送。請只在可信任的網路使用。", color = colors.error)
                    }
                    if (saved == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(host, { host = it }, Modifier.weight(1f).testTag("${prefix}Host"),
                                label = { Text("主機名稱或 IP", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                enabled = enabled, singleLine = true, keyboardOptions = input.copy(keyboardType = KeyboardType.Uri))
                            OutlinedTextField(port, { port = it }, Modifier.width(90.dp).testTag("${prefix}Port"),
                                label = { Text("連接埠") }, enabled = enabled, singleLine = true,
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Number))
                        }
                        OutlinedTextField(share, { share = it }, Modifier.fillMaxWidth().testTag("${prefix}Share"),
                            label = { Text(when (protocol) {
                                Protocol.SMB -> "共享名稱"
                                Protocol.NFS -> "匯出路徑"
                                else -> "起始路徑"
                            }) },
                            placeholder = { Text(if (protocol == Protocol.SMB) "例如 Documents" else "例如 /data") },
                            enabled = enabled, singleLine = true, keyboardOptions = input)
                    } else {
                        Text(saved.address, color = colors.primary,
                            fontWeight = FontWeight.Medium)
                        if (protocol == Protocol.SFTP) SelectionContainer {
                            Text(saved.hostKey, fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    if (protocol == Protocol.NFS) {
                        val numeric = input.copy(keyboardType = KeyboardType.Number)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(uid, { uid = it }, Modifier.weight(1f).testTag("nfsUid"),
                                label = { Text("UID") }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                            OutlinedTextField(gid, { gid = it }, Modifier.weight(1f).testTag("nfsGid"),
                                label = { Text("GID") }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                        }
                        OutlinedTextField(mountPort, { mountPort = it }, Modifier.fillMaxWidth().testTag("nfsMountPort"),
                            label = { Text("掛載埠（留空自動查詢）") }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                        Text("NFSv3 使用未加密的 TCP 連線。伺服器需允許非特權來源埠。", color = colors.onSurfaceVariant)
                    }
                    if (protocol == Protocol.SMB || protocol == Protocol.FTP) Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (protocol == Protocol.SMB) "訪客登入" else "匿名登入", Modifier.weight(1f), fontSize = 16.sp)
                        Switch(guest, {
                            guest = it
                            password = ""
                            showPassword = false
                        }, enabled = enabled, modifier = Modifier.testTag("${prefix}Guest"))
                    }
                    if (!guest && protocol != Protocol.NFS) {
                        OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth().testTag("${prefix}Username"),
                            label = { Text("使用者名稱") }, enabled = enabled, singleLine = true, keyboardOptions = input)
                        if (protocol == Protocol.SFTP) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (mode in listOf(false, true)) {
                                    FilterChip(selected = mode == useKey, enabled = enabled, onClick = {
                                        if (mode != useKey) {
                                            login.useKey = mode
                                            showPassword = false
                                            password = ""
                                            phrase = ""
                                            login.importError = null
                                            privateKey?.fill(0)
                                            privateKey = null
                                            keep = if (mode == saved?.privateKeyLogin) previous else Remember()
                                        }
                                    }, label = { Text(if (mode) "私鑰" else "密碼") })
                                }
                            }
                        }
                        if (useKey) {
                            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = enabled,
                                modifier = Modifier.fillMaxWidth().testTag("sftpImportKey")) {
                                Text(when {
                                    privateKey != null -> "已匯入私鑰，點此更換"
                                    reuseKey -> "沿用已儲存的私鑰，點此更換"
                                    else -> "匯入私鑰（OpenSSH 或 PEM）"
                                })
                            }
                            if (login.importError != null && (reuseKey || privateKey != null)) {
                                TextButton({ login.importError = null }) { Text("改用原來的私鑰") }
                            }
                            SaveField("記住私鑰", keep.key, enabled) { keep = keep.copy(key = it) }
                            OutlinedTextField(phrase, { phrase = it }, Modifier.fillMaxWidth().testTag("sftpPassphrase"),
                                label = { Text(if (reusePhrase) "Passphrase（留空沿用）" else "Passphrase（選填）") },
                                enabled = enabled, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Password))
                            SaveField("記住 Passphrase", keep.passphrase, enabled) { keep = keep.copy(passphrase = it) }
                        } else {
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("${prefix}Password"),
                                label = { Text(if (reusePassword) "密碼（留空沿用）" else "密碼") }, enabled = enabled, singleLine = true,
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Password),
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconAction(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        if (showPassword) "隱藏密碼" else "顯示密碼") { showPassword = !showPassword }
                                })
                            SaveField("記住密碼", keep.password, enabled) { keep = keep.copy(password = it) }
                        }
                        if (keep.any) SaveField("使用生物辨識或螢幕鎖定解鎖", keep.locked, enabled) {
                            keep = keep.copy(locked = it)
                        }
                        if (protocol == Protocol.SMB) OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(),
                            label = { Text("網域（選填）") }, enabled = enabled, singleLine = true, keyboardOptions = input)
                    }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("${prefix}Name"),
                        label = { Text("連線名稱（選填）") }, enabled = enabled, singleLine = true,
                        keyboardOptions = input.copy(imeAction = ImeAction.Done))
                    Text(when {
                        guest || protocol == Protocol.NFS -> "連線成功後會儲存設定。"
                        keep.any -> "連線成功後只會加密保存勾選的憑證。"
                        previous.any -> "連線成功後會清除之前儲存的憑證。"
                        else -> "連線成功後會儲存設定，憑證僅供本次使用。"
                    }, color = colors.onSurfaceVariant)
                }
            }
        },
        confirmButton = { Button(::submit, enabled = enabled && login.importError == null) { Text(if (enabled) "連線" else "連線中…") } },
        dismissButton = { TextButton(vm::cancelLogin) { Text("取消") } },
    )
}

@Composable private fun SaveField(label: String, selected: Boolean, enabled: Boolean, select: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(selected, enabled, onValueChange = select).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.padding(start = 12.dp))
    }
}

internal fun readPrivateKey(stream: InputStream): ByteArray {
    val bytes = ByteArray(MAX_KEY_BYTES + 1)
    try {
        var count = 0
        while (count < bytes.size) {
            val read = stream.read(bytes, count, bytes.size - count)
            if (read < 0) break
            if (read == 0) throw StorageError(ErrorCode.SFTP_KEY_READ_FAILED)
            count += read
        }
        if (count !in 1..MAX_KEY_BYTES) throw StorageError(ErrorCode.SFTP_KEY_SIZE_INVALID)
        return bytes.copyOf(count)
    } finally {
        bytes.fill(0)
    }
}
