package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val codes = listOf(
    "[N]" to R.string.token_desc_n,
    "[E]" to R.string.token_desc_e,
    "[A]" to R.string.token_desc_a,
    "[N1-3]" to R.string.token_desc_n_first,
    "[N2,4]" to R.string.token_desc_n_mid,
    "[N-3-]" to R.string.token_desc_n_last,
    "[P]" to R.string.token_desc_p,
    "[G]" to R.string.token_desc_g,
    "[S]" to R.string.token_desc_s,
    "[C]" to R.string.token_desc_c,
    "[C:3]" to R.string.token_desc_c3,
    "[Caa+1]" to R.string.token_desc_caa,
    "[U]" to R.string.token_desc_u,
    "[L]" to R.string.token_desc_l,
    "[F]" to R.string.token_desc_f_upper,
    "[f]" to R.string.token_desc_f_lower,
    "[n]" to R.string.token_desc_n_case,
    "[YMD]" to R.string.token_desc_ymd,
    "[hms]" to R.string.token_desc_hms,
    "[Y]-[M]-[D]" to R.string.token_desc_y_m_d,
    "[T1]" to R.string.token_desc_t1,
    "[T2]" to R.string.token_desc_t2,
    "[T3]" to R.string.token_desc_t3,
    "[T4]" to R.string.token_desc_t4,
    "[R5]" to R.string.token_desc_r5,
    "[[]" to R.string.token_desc_lbracket,
    "[]]" to R.string.token_desc_rbracket,
)

private fun field(text: String) = TextFieldValue(text, TextRange(text.length))

@Composable fun NameMasks(session: RenameSession, showCodes: Boolean, setShowCodes: (Boolean) -> Unit) {
    val rules = session.rules
    var name by remember { mutableStateOf(field(rules.name)) }
    var extension by remember { mutableStateOf(field(rules.extension)) }
    var editingExtension by remember { mutableStateOf(false) }
    LaunchedEffect(rules) {
        if (rules.name != name.text) name = field(rules.name)
        if (rules.extension != extension.text) extension = field(rules.extension)
    }
    fun insert(code: String) {
        val text = if (editingExtension) extension else name
        val changed = text.text.replaceRange(text.selection.min, text.selection.max, code)
        val value = TextFieldValue(changed, TextRange(text.selection.min + code.length))
        if (editingExtension) extension = value else name = value
        session.rules = rules.copy(name = name.text, extension = extension.text)
        setShowCodes(false)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(name, { name = it; session.rules = rules.copy(name = it.text) },
            Modifier.weight(1.9f).onFocusChanged { if (it.isFocused) editingExtension = false }.testTag("nameMask"),
            label = { Text(stringResource(R.string.field_name_mask)) }, singleLine = true)
        OutlinedTextField(extension, { extension = it; session.rules = rules.copy(extension = it.text) },
            Modifier.weight(1f).onFocusChanged { if (it.isFocused) editingExtension = true }.testTag("extensionMask"),
            label = { Text(stringResource(R.string.field_extension_mask)) }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (code in listOf("[N]", "[E]", "[C]", "[YMD]", "[hms]")) {
                AssistChip({ insert(code) }, label = { Text(code, fontWeight = FontWeight.Medium, color = colors.primary) })
            }
        }
        IconAction(Icons.Rounded.AddCircleOutline, stringResource(R.string.cd_insert_token), colors.primary) { setShowCodes(true) }
    }
    Text(stringResource(R.string.rename_mask_hint), style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
    if (showCodes) AlertDialog(onDismissRequest = { setShowCodes(false) },
        title = {
            Text(stringResource(if (editingExtension) R.string.rename_insert_ext_token_title else R.string.rename_insert_name_token_title))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((code, descRes) in codes) {
                    Row(Modifier.fillMaxWidth().clickable { insert(code) }.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(code, Modifier.width(87.dp), color = colors.primary, fontWeight = FontWeight.Bold)
                        Text(stringResource(descRes), fontSize = 14.sp)
                    }
                }
            }
        }, confirmButton = { TextButton({ setShowCodes(false) }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable private fun RowScope.Option(label: String, checked: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.weight(1f).clickable { set(!checked) }.heightIn(min = 42.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 14.sp)
    }
}

@Composable fun ReplacementSettings(session: RenameSession) {
    val r = session.rules
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.find, { session.rules = r.copy(find = it) },
            Modifier.weight(1f).testTag("find"), label = { Text(stringResource(R.string.field_find)) }, singleLine = true)
        OutlinedTextField(r.replacement, { session.rules = r.copy(replacement = it) },
            Modifier.weight(1f).testTag("replacement"), label = { Text(stringResource(R.string.field_replace_with)) }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row {
        Option(stringResource(R.string.rename_opt_match_case), r.matchCase) { session.rules = r.copy(matchCase = it) }
        Option(stringResource(R.string.rename_opt_first_only), r.firstOnly) { session.rules = r.copy(firstOnly = it) }
    }
    Row {
        Option(stringResource(R.string.rename_opt_include_ext), r.includeExtension) { session.rules = r.copy(includeExtension = it) }
        Option(stringResource(R.string.rename_opt_regex), r.regex) { session.rules = r.copy(regex = it) }
    }
    Row { Option(stringResource(R.string.rename_opt_substitute_all), r.substitute) { session.rules = r.copy(substitute = it) } }
    Text(
        stringResource(if (r.regex) R.string.rename_replace_regex_hint else R.string.rename_replace_wildcard_hint),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable fun CounterSettings(session: RenameSession) {
    val r = session.rules
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.start, { session.rules = r.copy(start = it) }, Modifier.weight(1f),
            label = { Text(stringResource(R.string.field_counter_start)) }, singleLine = true)
        OutlinedTextField(r.step, { session.rules = r.copy(step = it) }, Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.field_counter_step)) }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.width, { session.rules = r.copy(width = it) }, Modifier.weight(1f),
            label = { Text(stringResource(R.string.field_counter_digits)) }, singleLine = true)
        OutlinedTextField(r.repeat, { session.rules = r.copy(repeat = it) }, Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.field_counter_repeat)) }, singleLine = true)
    }
    Spacer(Modifier.height(10.dp))
    Text(stringResource(R.string.rename_counter_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (!r.name.contains("[C") && !r.extension.contains("[C")) {
        TextButton({ session.rules = r.copy(name = r.name + "_[C]") }) {
            Text(stringResource(R.string.action_append_counter))
        }
    }
}
