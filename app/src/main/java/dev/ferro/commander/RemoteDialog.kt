package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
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

@Composable fun NetworkPlaces(vm: CommanderModel, close: () -> Unit) {
    HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(vertical = 6.dp))
    Text("網路", Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
        color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    vm.remotes.saved.forEach { profile ->
        key(profile.id) { SavedShare(profile, vm, close) }
    }
    Choice(Icons.Rounded.AddCircleOutline, "新增 Samba 連線", "SMB 2 / 3  ·  NAS、Windows 共享資料夾") {
        close()
        vm.showLogin()
    }
}

@Composable private fun SavedShare(profile: RemoteProfile, vm: CommanderModel, close: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val session = vm.store.sources.find { it.id == profile.id } as? SmbStorage
    val connected = session?.connected == true
    Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val status = if (connected) "已連線" else "未連線"
            val identity = if (profile.guest) "訪客" else profile.username
            Choice(if (connected) Icons.Rounded.Dns else Icons.Rounded.Lan, profile.label,
                "$status  ·  $identity  ·  ${profile.host}/${profile.share}") {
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
        text = { Text("移除「${profile.label}」及相關書籤？伺服器上的檔案會保留。") },
        confirmButton = { TextButton({ vm.disconnect(profile.id, forget = true) }) { Text("移除", color = colors.error) } },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } }
    )
}

@Composable fun RemoteDialog(vm: CommanderModel, login: RemoteLogin) {
    val saved = login.saved
    var host by remember { mutableStateOf(saved?.host.orEmpty()) }
    var port by remember { mutableStateOf((saved?.port ?: 445).toString()) }
    var share by remember { mutableStateOf(saved?.share.orEmpty()) }
    var name by remember { mutableStateOf(saved?.name.orEmpty()) }
    var username by remember { mutableStateOf(saved?.username.orEmpty()) }
    var domain by remember { mutableStateOf(saved?.domain.orEmpty()) }
    var guest by remember { mutableStateOf(saved?.guest == true) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val enabled = !login.busy
    val input = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false)

    fun submit() {
        vm.connect(password.toCharArray()) {
            val profile = RemoteProfile(host = host.trim(), port = port.toIntOrNull() ?: 0, share = share.trim(),
                username = if (guest) "" else username.trim(), domain = if (guest) "" else domain.trim(),
                guest = guest, name = name.trim())
            if (saved == null) profile else profile.copy(id = saved.id)
        }
    }

    AlertDialog(
        onDismissRequest = vm::cancelLogin,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Dns, null, tint = colors.primary)
                Text(if (saved == null) "新增 Samba 連線" else "連線至 Samba", fontSize = 20.sp,
                    fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                login.error?.let { Text(it, color = colors.error) }
                if (login.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (saved == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(host, { host = it }, Modifier.weight(1f).testTag("smbHost"),
                                label = { Text("主機名稱或 IP", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                enabled = enabled, singleLine = true, keyboardOptions = input.copy(keyboardType = KeyboardType.Uri))
                            OutlinedTextField(port, { port = it }, Modifier.width(90.dp).testTag("smbPort"),
                                label = { Text("連接埠") }, enabled = enabled, singleLine = true,
                                keyboardOptions = input.copy(keyboardType = KeyboardType.Number))
                        }
                        OutlinedTextField(share, { share = it }, Modifier.fillMaxWidth().testTag("smbShare"),
                            label = { Text("共享名稱") }, placeholder = { Text("例如 Documents") },
                            enabled = enabled, singleLine = true, keyboardOptions = input)
                    } else {
                        Text("${saved.host}:${saved.port}  /  ${saved.share}", color = colors.primary,
                            fontWeight = FontWeight.Medium)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("訪客登入", Modifier.weight(1f), fontSize = 16.sp)
                        Switch(guest, {
                            guest = it
                            password = ""
                            showPassword = false
                        }, enabled = enabled, modifier = Modifier.testTag("smbGuest"))
                    }
                    if (!guest) {
                        OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth().testTag("smbUsername"),
                            label = { Text("使用者名稱") }, enabled = enabled, singleLine = true, keyboardOptions = input)
                        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("smbPassword"),
                            label = { Text("密碼") }, enabled = enabled, singleLine = true,
                            keyboardOptions = input.copy(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconAction(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    if (showPassword) "隱藏密碼" else "顯示密碼") { showPassword = !showPassword }
                            })
                        OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(),
                            label = { Text("網域（選填）") }, enabled = enabled, singleLine = true, keyboardOptions = input)
                    }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("smbName"),
                        label = { Text("連線名稱（選填）") }, enabled = enabled, singleLine = true,
                        keyboardOptions = input.copy(imeAction = ImeAction.Done))
                    Text(if (guest) "僅在信任的網路使用訪客登入。連線成功後會儲存設定。"
                        else "連線成功後會儲存設定，密碼僅供本次登入使用。", color = colors.onSurfaceVariant)
                }
            }
        },
        confirmButton = { Button(::submit, enabled = enabled) { Text(if (enabled) "連線" else "連線中…") } },
        dismissButton = { TextButton(vm::cancelLogin) { Text("取消") } },
    )
}
