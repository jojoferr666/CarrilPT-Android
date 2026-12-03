package pt.carril.app.ui.follow

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.carril.app.follow.FollowState

class FollowController(
    private val followed: Set<Int>,
    val start: (Int, String) -> Unit,
    val stop: (Int) -> Unit,
) {
    /** O comboio está a ser seguido (vários comboios podem ser seguidos ao mesmo tempo). */
    fun isFollowing(n: Int) = n in followed
    fun toggle(n: Int, date: String) = if (isFollowing(n)) stop(n) else start(n, date)
}

/** Seguir comboios com notificações (pede a permissão de notificações no Android 13+). */
@Composable
fun rememberFollowController(): FollowController {
    val context = LocalContext.current
    val targets by FollowState.targets.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        // Mesmo sem permissão o seguimento corre (widgets), mas sem notificações visíveis.
        pending?.let { (n, d) -> FollowState.start(context, n, d) }
        pending = null
    }
    return FollowController(
        followed = targets.filter { it.journey == null }.map { it.trainNumber }.toSet(),
        start = { n, d ->
            val needsPermission = Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pending = n to d
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                FollowState.start(context, n, d)
            }
        },
        stop = { n -> FollowState.stopTrain(context, n) },
    )
}

@Composable
fun FollowButton(controller: FollowController, number: Int, date: String, modifier: Modifier = Modifier) {
    val following = controller.isFollowing(number)
    FilledTonalButton(onClick = { controller.toggle(number, date) }, modifier = modifier) {
        AnimatedContent(targetState = following, label = "follow") { f ->
            Icon(if (f) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone, null, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(if (following) "A notificar" else "Notificar")
    }
}

@Composable
fun FollowIconButton(controller: FollowController, number: Int, date: String) {
    val following = controller.isFollowing(number)
    IconButton(onClick = { controller.toggle(number, date) }) {
        Icon(
            if (following) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
            contentDescription = if (following) "Deixar de seguir com notificações" else "Seguir com notificações",
            tint = if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}
