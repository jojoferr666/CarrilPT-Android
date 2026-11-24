package pt.carril.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pt.carril.app.AppContainer
import pt.carril.app.data.local.Settings

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer não fornecido") }
val LocalSettings = staticCompositionLocalOf { Settings() }
val LocalDarkTheme = staticCompositionLocalOf { false }

/** Cria um ViewModel com acesso ao [AppContainer]. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM,
): VM {
    val container = LocalAppContainer.current
    return viewModel(
        key = key,
        factory = viewModelFactory { initializer { create(container) } },
    )
}
