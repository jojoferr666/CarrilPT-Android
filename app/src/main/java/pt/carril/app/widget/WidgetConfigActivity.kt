package pt.carril.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pt.carril.app.CarrilApp
import pt.carril.app.data.repo.StationResult
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.theme.CarrilTheme
import pt.carril.app.ui.theme.isAppInDarkTheme

/** Escolha do comboio ou da estação de um widget. */
class WidgetConfigActivity : ComponentActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(Activity.RESULT_CANCELED)
        widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish(); return
        }
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider?.className
        val isStation = provider == StationWidgetProvider::class.java.name
        val container = (application as CarrilApp).container

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            CarrilTheme(darkTheme = isAppInDarkTheme(settings.themeMode)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (isStation) StationPicker(container) { code, name -> doneStation(code, name) }
                    else TrainPicker(container) { n -> doneTrain(n) }
                }
            }
        }
    }

    private fun finishOk() {
        WidgetWorker.runNow(this)
        WidgetWorker.schedule(this)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }

    private fun doneTrain(number: Int) {
        WidgetPrefs.setTrain(this, widgetId, number)
        finishOk()
    }

    private fun doneStation(code: String, name: String) {
        WidgetPrefs.setStation(this, widgetId, code, name)
        finishOk()
    }
}

@Composable
private fun TrainPicker(container: pt.carril.app.AppContainer, onPick: (Int) -> Unit) {
    val local by container.local.data.collectAsStateWithLifecycle()
    var number by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(20.dp)) {
        Text("Widget de comboio", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Escolhe o comboio a mostrar. Aparece o atraso, a estação atual e a próxima paragem.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = number,
            onValueChange = { v -> number = v.filter { it.isDigit() }.take(6) },
            label = { Text("Número do comboio") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = { number.toIntOrNull()?.let(onPick) }, enabled = number.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Usar este comboio")
        }
        if (local.favoriteTrains.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Favoritos", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                items(local.favoriteTrains) { n ->
                    ListRow(
                        title = "Comboio $n",
                        leading = { Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = { onPick(n) },
                    )
                    RowDivider(56.dp)
                }
            }
        }
    }
}

@Composable
private fun StationPicker(container: pt.carril.app.AppContainer, onPick: (String, String) -> Unit) {
    val local by container.local.data.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StationResult>>(emptyList()) }
    LaunchedEffect(query) {
        delay(200)
        results = runCatching { container.rail.searchStations(query) }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(20.dp), verticalArrangement = Arrangement.Top) {
        Text("Widget de estação", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Escolhe a estação. O widget mostra os próximos comboios, o atraso e a linha.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Pesquisar estação") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (query.length < 2) {
                items(local.favoriteStations) { code ->
                    val name = container.live.stationName(code) ?: code
                    ListRow(
                        title = name,
                        leading = { Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = { onPick(code, name) },
                    )
                    RowDivider(56.dp)
                }
            }
            items(results) { s ->
                ListRow(
                    title = s.name,
                    leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { onPick(s.code, s.name) },
                )
                RowDivider(56.dp)
            }
        }
    }
}
