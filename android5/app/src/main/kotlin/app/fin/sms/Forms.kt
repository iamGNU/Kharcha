@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
package app.fin.sms

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** One question on a form. kind: text, money, number, date or pick (options are value to label). */
internal class Field(val key: String, val label: String, val kind: String = "text", val options: List<Pair<String, String>> = emptyList(),
            val hint: String = "", val help: String = "", val show: (Map<String, String>) -> Boolean = { true })

/** A sheet of questions with Save, used for accounts, regular payments, FDs, policies, goals and "about you". */
@Composable
internal fun FormSheet(title: String, fields: List<Field>, initial: Map<String, String> = emptyMap(), intro: String = "", saveLabel: String = "Save",
              deleteLabel: String? = null, onDelete: () -> Unit = {}, onClose: () -> Unit,
              validate: (Map<String, String>) -> String? = { null }, onSave: (Map<String, String>) -> Unit) {
    val v = remember { mutableStateMapOf<String, String>().apply { putAll(initial) } }
    var error by remember { mutableStateOf("") }
    var dateFor by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            if (intro.isNotEmpty()) Muted(intro)
            for (f in fields) {
                if (!f.show(v)) continue
                when (f.kind) {
                    "pick" -> Column {
                        Muted(f.label, size = 13)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((value, label) in f.options) FilterChip(v[f.key] == value, { v[f.key] = value; error = "" }, { Text(label) })
                        }
                    }
                    "multi" -> Column {
                        Muted(f.label, size = 13)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val on = (v[f.key] ?: "").split(";").filter { it.isNotEmpty() }
                            for ((value, label) in f.options) FilterChip(on.contains(value),
                                { v[f.key] = (if (on.contains(value)) on - value else on + value).joinToString(";") }, { Text(label) })
                        }
                    }
                    "date" -> OutlinedTextField(v[f.key]?.takeIf { it.isNotEmpty() }?.let { dayLabel(it) } ?: "", {}, Modifier.fillMaxWidth(), readOnly = true,
                        label = { Text(f.label) }, shape = MaterialTheme.shapes.medium,
                        trailingIcon = { TextButton(onClick = { dateFor = f.key }) { Text("Pick") } })
                    else -> OutlinedTextField(v[f.key] ?: "", { v[f.key] = it; error = "" }, Modifier.fillMaxWidth(), label = { Text(f.label) },
                        placeholder = if (f.hint.isEmpty()) null else ({ Text(f.hint) }), singleLine = true, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = when (f.kind) {
                            "money" -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            "number" -> KeyboardOptions(keyboardType = KeyboardType.Number)
                            else -> KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                        })
                }
                if (f.help.isNotEmpty()) Muted(f.help, size = 13)
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            Button(onClick = { val e = validate(v); if (e != null) error = e else onSave(HashMap(v)) }, Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.medium) { Text(saveLabel, fontSize = 16.sp) }
            if (deleteLabel != null) TextButton(onClick = onDelete, Modifier.fillMaxWidth()) { Text(deleteLabel, color = MaterialTheme.colorScheme.error) }
        }
    }
    dateFor?.let { key ->
        val start = try { LocalDate.parse(v[key] ?: "") } catch (e: RuntimeException) { LocalDate.now() }
        val st = rememberDatePickerState(start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { dateFor = null }, confirmButton = {
            TextButton(onClick = { st.selectedDateMillis?.let { v[key] = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }; dateFor = null }) { Text("OK") }
        }) { DatePicker(st) }
    }
}

internal fun money(s: String?): java.math.BigDecimal? = Ledger.parse(s ?: "")?.takeIf { it.signum() > 0 }

/** A plain sheet with a title, for anything that isn't a form. */
@Composable
internal fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            content()
        }
    }
}
