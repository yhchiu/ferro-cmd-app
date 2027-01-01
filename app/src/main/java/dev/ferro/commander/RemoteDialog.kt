package dev.ferro.commander

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
    Text(stringResource(R.string.network_section_title), Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
        color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    vm.remotes.saved.forEach { profile ->
        key(profile.id) { SavedShare(profile, vm, close) }
    }
    for (protocol in listOf(Protocol.SMB, Protocol.SFTP, Protocol.FTP, Protocol.NFS)) {
        val hint = stringResource(when (protocol) {
            Protocol.SMB -> R.string.network_hint_smb
            Protocol.SFTP -> R.string.network_hint_sftp
            Protocol.FTP -> R.string.network_hint_ftp
            Protocol.NFS -> R.string.network_hint_nfs
        })
        Choice(Icons.Rounded.AddCircleOutline, stringResource(R.string.network_add_connection, protocol.title), hint) {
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
            val status = stringResource(if (connected) R.string.network_status_connected else R.string.network_status_disconnected)
            val identity = when {
                profile.protocol == Protocol.NFS -> stringResource(R.string.network_identity_uid, profile.uid)
                profile.guest -> stringResource(R.string.network_identity_guest)
                else -> profile.username
            }
            Choice(
                if (connected) Icons.Rounded.Dns else Icons.Rounded.Lan,
                profile.label,
                stringResource(R.string.network_share_subtitle, profile.protocol.name, status, identity, profile.address),
            ) {
                close()
                vm.navigate(Location(profile.id))
            }
        }
        Box {
            IconAction(Icons.Rounded.MoreVert, stringResource(R.string.cd_manage_connection, profile.label)) { menu = true }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.network_edit_login)) }, onClick = {
                    menu = false
                    close()
                    vm.showLogin(profile)
                })
                if (session != null) DropdownMenuItem(text = { Text(stringResource(R.string.network_disconnect)) }, onClick = {
                    menu = false
                    vm.disconnect(profile.id)
                })
                if (profile.protocol != Protocol.NFS) DropdownMenuItem(text = { Text(stringResource(R.string.network_clear_credentials)) }, onClick = {
                    menu = false
                    vm.clearCredentials(profile.id)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.network_remove_connection), color = colors.error) }, onClick = {
                    menu = false
                    confirm = true
                })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.network_remove_connection)) },
        text = { Text(stringResource(R.string.network_remove_confirm, profile.label)) },
        confirmButton = {
            TextButton({ confirm = false; vm.disconnect(profile.id, forget = true) }) {
                Text(stringResource(R.string.action_remove), color = colors.error)
            }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.action_cancel)) } }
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
                login.importError = if (e is StorageError) e.detail.toUiText()
                else UiText.Resource(R.string.msg_key_import_failed)
            } finally {
                read?.fill(0)
                importing = false
            }
        }
    }
    DisposableEffect(login) {
        onDispose {
            if (privateKey != null || importing) {
                login.importError = UiText.Resource(R.string.msg_key_reimport_after_recreate)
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
            title = { Text(stringResource(R.string.sftp_host_key_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${target.host}:${target.port}", fontWeight = FontWeight.Bold)
                    SelectionContainer { Text(target.hostKey, color = colors.primary) }
                    Text(stringResource(R.string.sftp_host_key_message))
                }
            },
            confirmButton = { Button({ connect { target } }) { Text(stringResource(R.string.sftp_trust_and_connect)) } },
            dismissButton = { TextButton(vm::cancelLogin) { Text(stringResource(R.string.action_cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = vm::cancelLogin,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Dns, null, tint = colors.primary)
                Text(
                    stringResource(if (saved == null) R.string.network_add_connection else R.string.network_connect_to, protocol.title),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (login.importError ?: login.error)?.let { Text(it.asString(), color = colors.error) }
                if (!enabled) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (protocol == Protocol.FTP) {
                        Text(stringResource(R.string.ftp_plaintext_warning), color = colors.error)
                    }
                    if (saved == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(host, { host = it }, Modifier.weight(1f).testTag("${prefix}Host"),
                                label = { Text(stringResource(R.string.field_host), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                enabled = enabled, singleLine = true, keyboardOptions = input.copy(keyboardType = KeyboardType.Uri))
                            OutlinedTextField(port, { port = it }, Modifier.width(90.dp).testTag("${prefix}Port"),
                                label = { Text(stringResource(R.string.field_port), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                enabled = enabled, singleLine = true,
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Number))
                        }
                        OutlinedTextField(share, { share = it }, Modifier.fillMaxWidth().testTag("${prefix}Share"),
                            label = {
                                Text(stringResource(when (protocol) {
                                    Protocol.SMB -> R.string.field_share_name
                                    Protocol.NFS -> R.string.field_export_path
                                    else -> R.string.field_start_path
                                }))
                            },
                            placeholder = {
                                Text(stringResource(if (protocol == Protocol.SMB) R.string.placeholder_smb_share else R.string.placeholder_remote_path))
                            },
                            enabled = enabled, singleLine = true, keyboardOptions = input)
                    } else {
                        Text(saved.address, color = colors.primary, fontWeight = FontWeight.Medium)
                        if (protocol == Protocol.SFTP) SelectionContainer {
                            Text(saved.hostKey, fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    if (protocol == Protocol.NFS) {
                        val numeric = input.copy(keyboardType = KeyboardType.Number)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(uid, { uid = it }, Modifier.weight(1f).testTag("nfsUid"),
                                label = { Text(stringResource(R.string.field_uid)) }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                            OutlinedTextField(gid, { gid = it }, Modifier.weight(1f).testTag("nfsGid"),
                                label = { Text(stringResource(R.string.field_gid)) }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                        }
                        OutlinedTextField(mountPort, { mountPort = it }, Modifier.fillMaxWidth().testTag("nfsMountPort"),
                            label = { Text(stringResource(R.string.field_mount_port)) }, enabled = enabled, singleLine = true, keyboardOptions = numeric)
                        Text(stringResource(R.string.nfs_unencrypted_hint), color = colors.onSurfaceVariant)
                    }
                    if (protocol == Protocol.SMB || protocol == Protocol.FTP) Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(if (protocol == Protocol.SMB) R.string.login_guest else R.string.login_anonymous),
                            Modifier.weight(1f), fontSize = 16.sp)
                        Switch(guest, {
                            guest = it
                            password = ""
                            showPassword = false
                        }, enabled = enabled, modifier = Modifier.testTag("${prefix}Guest"))
                    }
                    if (!guest && protocol != Protocol.NFS) {
                        OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth().testTag("${prefix}Username"),
                            label = { Text(stringResource(R.string.field_username)) }, enabled = enabled, singleLine = true, keyboardOptions = input)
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
                                    }, label = {
                                        Text(stringResource(if (mode) R.string.auth_mode_private_key else R.string.auth_mode_password))
                                    })
                                }
                            }
                        }
                        if (useKey) {
                            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = enabled,
                                modifier = Modifier.fillMaxWidth().testTag("sftpImportKey")) {
                                Text(stringResource(when {
                                    privateKey != null -> R.string.sftp_key_imported_replace
                                    reuseKey -> R.string.sftp_key_saved_replace
                                    else -> R.string.sftp_key_import_button
                                }))
                            }
                            if (login.importError != null && (reuseKey || privateKey != null)) {
                                TextButton({ login.importError = null }) { Text(stringResource(R.string.sftp_key_use_previous)) }
                            }
                            SaveField(stringResource(R.string.remember_private_key), keep.key, enabled) { keep = keep.copy(key = it) }
                            OutlinedTextField(phrase, { phrase = it }, Modifier.fillMaxWidth().testTag("sftpPassphrase"),
                                label = {
                                    Text(stringResource(if (reusePhrase) R.string.field_passphrase_reuse else R.string.field_passphrase_optional))
                                },
                                enabled = enabled, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Password))
                            SaveField(stringResource(R.string.remember_passphrase), keep.passphrase, enabled) {
                                keep = keep.copy(passphrase = it)
                            }
                        } else {
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("${prefix}Password"),
                                label = {
                                    Text(stringResource(if (reusePassword) R.string.field_password_reuse else R.string.field_password))
                                },
                                enabled = enabled, singleLine = true,
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Password),
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconAction(
                                        if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        stringResource(if (showPassword) R.string.cd_hide_password else R.string.cd_show_password),
                                    ) { showPassword = !showPassword }
                                })
                            SaveField(stringResource(R.string.remember_password), keep.password, enabled) {
                                keep = keep.copy(password = it)
                            }
                        }
                        if (keep.any) SaveField(stringResource(R.string.unlock_with_biometrics), keep.locked, enabled) {
                            keep = keep.copy(locked = it)
                        }
                        if (protocol == Protocol.SMB) OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.field_domain_optional)) }, enabled = enabled, singleLine = true, keyboardOptions = input)
                    }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("${prefix}Name"),
                        label = { Text(stringResource(R.string.field_connection_name_optional)) }, enabled = enabled, singleLine = true,
                        keyboardOptions = input.copy(imeAction = ImeAction.Done))
                    Text(
                        stringResource(when {
                            guest || protocol == Protocol.NFS -> R.string.connection_save_settings_only
                            keep.any -> R.string.connection_save_selected_credentials
                            previous.any -> R.string.connection_clear_old_credentials
                            else -> R.string.connection_session_only_credentials
                        }),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(::submit, enabled = enabled && login.importError == null) {
                Text(stringResource(if (enabled) R.string.action_connect else R.string.status_connecting))
            }
        },
        dismissButton = { TextButton(vm::cancelLogin) { Text(stringResource(R.string.action_cancel)) } },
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
