package pt.carril.app.ui.contrib

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.carril.app.data.model.FleetCatalog
import pt.carril.app.data.model.TrainModel
import pt.carril.app.data.remote.CarrilOccurrence
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.components.ListRow
import pt.carril.app.util.TimeUtils

/** Iniciar/terminar sessão como contribuidor da CarrilPT (conta do Supabase). */
@Composable
fun ContributorDialog(onDismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf(settings.contributorEmail.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    if (settings.isContributor) {
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Outlined.LockOpen, null) },
            title = { Text("Contribuidor CarrilPT") },
            text = {
                Text(
                    "Sessão iniciada como ${settings.contributorName}" + (settings.contributorEmail?.let { " ($it)" } ?: "") +
                        ". Podes indicar a unidade de cada comboio (na página do comboio) e escrever ocorrências.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
            dismissButton = {
                TextButton(onClick = { scope.launch { container.contrib.logout(); onDismiss() } }) { Text("Terminar sessão") }
            },
        )
        return
    }

    val err = error
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Outlined.Lock, null) },
        title = { Text("Contribuidor CarrilPT") },
        text = {
            Column {
                Text(
                    if (container.contrib.enabled) "Conta de contribuidor da CarrilPT (criada no teu Supabase)."
                    else "Liga primeiro o Supabase (vê o README) para poderes contribuir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); error = null },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = { Text("Palavra-passe") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    isError = err != null,
                    supportingText = if (err != null) ({ Text(err) }) else null,
                    shape = MaterialTheme.shapes.small,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && container.contrib.enabled && email.contains('@') && password.isNotEmpty(),
                onClick = {
                    busy = true
                    scope.launch {
                        val r = runCatching { container.contrib.login(email, password) }
                        busy = false
                        r.onSuccess { password = ""; onDismiss() }
                            .onFailure { error = it.message ?: "Não foi possível iniciar sessão." }
                    }
                },
            ) { Text(if (busy) "A entrar…" else "Entrar") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Normaliza números de unidade: "457" → "0457" (unidades de 3 dígitos levam zero à esquerda). */
fun normalizeUnits(raw: String): List<String> =
    raw.split(',', ';', '+', '\n', ' ')
        .map { it.trim().uppercase() }
        .filter { it.isNotEmpty() }
        .map { t -> if (t.all { it.isDigit() } && t.length == 3) "0$t" else t }
        .distinct()
        .take(6)

/**
 * Indicar as unidades que fazem um serviço: uma linha por unidade, cada uma com o seu número e o
 * seu modelo (ex.: uma LOC 5600 a rebocar uma UTE 2240). Sem modelo escolhido, usa-se o do número.
 */
@Composable
fun UnitContributionDialog(
    train: Int,
    dateLabel: String,
    initialUnits: List<String>,
    initialModels: List<TrainModel?>,
    typicalModel: TrainModel?,
    canDelete: Boolean,
    operator: String? = null,
    onSave: suspend (models: List<TrainModel?>, units: List<String>) -> Unit,
    onDelete: suspend () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Números e modelos (nome; "" = automático pelo número), uma entrada por unidade.
    var numbers by rememberSaveable { mutableStateOf(ArrayList(initialUnits.ifEmpty { listOf("") })) }
    var models by rememberSaveable {
        mutableStateOf(ArrayList(numbers.indices.map { i ->
            (initialModels.getOrNull(i) ?: if (initialUnits.isEmpty()) typicalModel else null)?.name.orEmpty()
        }))
    }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = numbers.indices.map { i -> normalizeUnits(numbers[i]).firstOrNull() to FleetCatalog.modelNamed(models.getOrNull(i)) }
    val filled = rows.filter { it.first != null }

    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            val r = runCatching { block() }
            busy = false
            r.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Não foi possível guardar." }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Unidades do comboio $train") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(dateLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                numbers.indices.forEach { i ->
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Unidade ${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        if (numbers.size > 1) {
                            IconButton(onClick = {
                                numbers = ArrayList(numbers.filterIndexed { j, _ -> j != i })
                                models = ArrayList(models.filterIndexed { j, _ -> j != i })
                            }) { Icon(Icons.Outlined.Close, "Remover unidade ${i + 1}") }
                        }
                    }
                    OutlinedTextField(
                        value = numbers[i],
                        onValueChange = { v -> numbers = ArrayList(numbers).also { it[i] = v }; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Número (ex.: 0457)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next),
                        shape = MaterialTheme.shapes.small,
                    )
                    Spacer(Modifier.height(6.dp))
                    val auto = rows[i].first?.let { FleetCatalog.identify(it, operator = operator).model }?.takeIf { it.code != "—" }
                    ModelPicker(
                        selected = rows[i].second,
                        auto = auto,
                        onPick = { m -> models = ArrayList(models).also { it[i] = m?.name.orEmpty() } },
                    )
                }
                if (numbers.size < pt.carril.app.data.repo.ContribRepository.MAX_UNITS) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        numbers = ArrayList(numbers + "")
                        models = ArrayList(models + "")
                    }) {
                        Icon(Icons.Outlined.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Unidade")
                    }
                }
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && filled.isNotEmpty(), onClick = {
                run { onSave(filled.map { it.second }, filled.map { it.first!! }) }
            }) {
                Text(if (busy) "A guardar…" else "Guardar")
            }
        },
        dismissButton = {
            Row {
                if (canDelete) TextButton(enabled = !busy, onClick = { run { onDelete() } }) { Text("Apagar") }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}

/** Escolha do modelo de uma unidade, agrupado por série. Sem escolha: o modelo do número ([auto]). */
@Composable
private fun ModelPicker(selected: TrainModel?, auto: TrainModel?, onPick: (TrainModel?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                selected?.name ?: auto?.let { "Automático: ${it.name}" } ?: "Modelo (automático)",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Automático (pelo número)") }, onClick = { onPick(null); open = false })
            FleetCatalog.models.groupBy { it.code }.forEach { (series, list) ->
                HorizontalDivider()
                Text(
                    series,
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                list.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(m.name) },
                        onClick = { onPick(m); open = false },
                        trailingIcon = { if (m == selected) Icon(Icons.Outlined.Check, null) },
                    )
                }
            }
        }
    }
}

/** Escrever uma ocorrência (opcionalmente associada a um comboio e a uma estação). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OccurrenceDialog(
    initialTrain: Int?,
    onSave: suspend (text: String, train: Int?, station: String?, pinHours: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    // Mostrar no topo da app (vinheta na página inicial) durante algumas horas; por omissão até ao fim do dia.
    var pinHours by rememberSaveable { mutableStateOf(0) }
    val endOfDay = androidx.compose.runtime.remember {
        val now = java.time.ZonedDateTime.now(TimeUtils.Lisbon)
        java.time.Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(TimeUtils.Lisbon)).toMinutes().let { ((it + 59) / 60).toInt().coerceAtLeast(1) }
    }
    var train by rememberSaveable { mutableStateOf(initialTrain?.toString().orEmpty()) }
    var station by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Outlined.EditNote, null) },
        title = { Text("Nova ocorrência") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(280); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("O que se passa?") },
                    placeholder = { Text("ex.: Retido em Óbidos por avaria") },
                    supportingText = { Text(error ?: "${text.length}/280") },
                    isError = error != null,
                    minLines = 2,
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = train,
                    onValueChange = { v -> train = v.filter { it.isDigit() }.take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Comboio (opcional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = station,
                    onValueChange = { station = it.take(60) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Estação (opcional)") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Mostrar no topo da app", style = MaterialTheme.typography.bodyLarge)
                        Text("Aparece na página inicial de todos até fecharem", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.Switch(checked = pinHours > 0, onCheckedChange = { pinHours = if (it) endOfDay else 0 })
                }
                if (pinHours > 0) {
                    Text("Até", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        listOf(endOfDay to "Fim do dia", 12 to "12 h", 24 to "24 h", 36 to "36 h").distinctBy { it.first }.forEach { (h, label) ->
                            androidx.compose.material3.FilterChip(selected = pinHours == h, onClick = { pinHours = h }, label = { Text(label) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    val r = runCatching { onSave(text, train.toIntOrNull(), station.ifBlank { null }, pinHours) }
                    busy = false
                    r.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Não foi possível guardar." }
                }
            }) { Text(if (busy) "A publicar…" else "Publicar") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Linha de uma ocorrência da CarrilPT. */
@Composable
fun CarrilOccurrenceRow(o: CarrilOccurrence, onClick: (() -> Unit)?, trailing: (@Composable () -> Unit)? = null) {
    // Dia e hora em que foi reportada (ex.: "1 dez. 2026, 16:45"), igual para todos os utilizadores.
    val whenText = o.createdIso?.let { iso ->
        runCatching {
            // O trainstatus não mostra a hora: das ocorrências de lá fica só o dia.
            java.time.OffsetDateTime.parse(iso).atZoneSameInstant(TimeUtils.Lisbon)
                .format(java.time.format.DateTimeFormatter.ofPattern(if (o.fromTrainStatus) "d MMM yyyy" else "d MMM yyyy, HH:mm", java.util.Locale.forLanguageTag("pt-PT")))
        }.getOrNull()
    }
    ListRow(
        title = o.text,
        subtitle = listOfNotNull(
            "No topo da app".takeIf { o.pinned },
            o.train?.let { "Comboio $it" }, o.station, o.author, whenText,
            if (o.fromTrainStatus) "trainstatus.pt" else "CarrilPT",
        ).joinToString(" · ").ifBlank { null },
        leading = { Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.primary) },
        trailing = trailing,
        onClick = onClick,
    )
}
