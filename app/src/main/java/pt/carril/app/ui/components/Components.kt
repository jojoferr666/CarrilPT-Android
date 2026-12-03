package pt.carril.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.Cancelled
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.util.TimeUtils

// ---------- Estrutura ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = floatingActionButton,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        content = content,
    )
}

/** Cartão plano: superfície + contorno subtil, sem sombra nem gradiente. */
@Composable
fun FlatCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.animateContentSize().padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    /** Título maior (secções principais do Início). */
    large: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            if (caption != null) {
                Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(actionLabel) }
        }
    }
}

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline) },
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun RowDivider(inset: Dp = 16.dp) {
    HorizontalDivider(Modifier.padding(start = inset), color = MaterialTheme.colorScheme.outlineVariant)
}

// ---------- Indicadores ----------

@Composable
fun ServiceBadge(category: ServiceCategory, modifier: Modifier = Modifier, large: Boolean = false) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(category.color)
            .padding(horizontal = if (large) 8.dp else 6.dp, vertical = if (large) 3.dp else 1.dp)
            .semantics { contentDescription = category.label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            category.short,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (large) 13.sp else 11.sp,
            maxLines = 1,
        )
    }
}

fun delayColor(seconds: Int?): Color = when {
    seconds == null -> Cancelled
    seconds <= 300 -> OnTime
    seconds <= 900 -> SmallDelay
    else -> BigDelay
}

@Composable
fun DelayChip(delaySeconds: Int?, modifier: Modifier = Modifier, cancelled: Boolean = false) {
    val (label, color) = when {
        cancelled -> "Suprimido" to BigDelay
        delaySeconds == null -> return
        delaySeconds <= 0 -> (if (delaySeconds < -60) TimeUtils.formatDelaySeconds(delaySeconds) ?: "A horas" else "A horas") to OnTime
        else -> (TimeUtils.formatDelaySeconds(delaySeconds) ?: "") to delayColor(delaySeconds)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f),
        contentColor = color,
    ) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.clip(CircleShape).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = color,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
fun LiveDot(modifier: Modifier = Modifier, color: Color = pt.carril.app.ui.theme.LiveAmber) {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "liveAlpha",
    )
    Box(
        modifier
            .size(8.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
) {
    FlatCard(modifier, onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        // O número "rola" quando muda.
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
            },
            label = "stat",
        ) { v ->
            Text(v, style = MaterialTheme.typography.headlineSmall, color = valueColor, maxLines = 1)
        }
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

// ---------- Estados ----------

@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String? = null) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CarrilLoader(size = 56.dp)
        if (label != null) {
            Spacer(Modifier.height(12.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MessageState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) =
    MessageState(
        icon = Icons.Outlined.CloudOff,
        title = "Não foi possível carregar",
        message = message,
        actionLabel = if (onRetry != null) "Tentar novamente" else null,
        onAction = onRetry,
        modifier = modifier,
    )

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun FullScreenCenter(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, content = content)
}


/**
 * O indicador de "a carregar" da CarrilPT (proposta 2 das animações): um ponto ao vivo que emite
 * duas ondas, uma a cada 0,8 s. Substitui o círculo a rodar do Material.
 */
@Composable
fun CarrilLoader(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 48.dp) {
    val color = MaterialTheme.colorScheme.primary
    val inner = MaterialTheme.colorScheme.primaryContainer
    val phase by androidx.compose.animation.core.rememberInfiniteTransition(label = "loader").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    androidx.compose.foundation.Canvas(modifier.size(size).semantics { contentDescription = "A carregar" }) {
        val r = this.size.minDimension / 2
        for (off in floatArrayOf(0f, 0.5f)) {
            val q = (phase + off) % 1f
            drawCircle(color, radius = r * (0.28f + 0.68f * q), alpha = (1f - q) * 0.9f,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * (0.1f * (1f - q) + 0.025f)))
        }
        val pulse = 1f + 0.08f * kotlin.math.sin(phase * 2f * Math.PI.toFloat())
        drawCircle(inner, radius = r * 0.3f * pulse)
        drawCircle(color, radius = r * 0.2f * pulse)
    }
}

/** Cor dos blocos do esqueleto, a pulsar devagar (igual em todos os esqueletos do ecrã). */
@Composable
fun skeletonColor(): Color {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)
}

/** Um bloco cinzento do esqueleto. */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp? = null,
    height: androidx.compose.ui.unit.Dp = 14.dp,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.extraSmall,
    color: Color = skeletonColor(),
) {
    Box(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).height(height).background(color, shape))
}

/**
 * Esqueleto das partidas e chegadas: cada linha tem a forma da linha real (hora, etiqueta da
 * categoria, destino e linha de baixo), com o mesmo espaçamento e separadores.
 */
@Composable
fun SkeletonBoardRows(rows: Int = 9) {
    val c = skeletonColor()
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "A carregar" }) {
        repeat(rows) { i ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(62.dp)) { SkeletonBlock(width = 46.dp, height = 20.dp, color = c) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SkeletonBlock(width = 24.dp, height = 24.dp, shape = RoundedCornerShape(6.dp), color = c)
                        Spacer(Modifier.width(8.dp))
                        SkeletonBlock(width = if (i % 3 == 0) 150.dp else if (i % 3 == 1) 110.dp else 170.dp, height = 18.dp, color = c)
                    }
                    SkeletonBlock(width = if (i % 2 == 0) 230.dp else 190.dp, height = 12.dp, color = c)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

/** Esqueleto de um cartão de viagem (horas, barra dos comboios e linha dos transbordos). */
@Composable
fun SkeletonJourneyCard(color: Color = skeletonColor()) {
    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkeletonBlock(width = 64.dp, height = 26.dp, color = color)
            Spacer(Modifier.weight(1f))
            SkeletonBlock(width = 40.dp, height = 12.dp, color = color)
            Spacer(Modifier.weight(1f))
            SkeletonBlock(width = 64.dp, height = 26.dp, color = color)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkeletonBlock(width = 10.dp, height = 10.dp, shape = CircleShape, color = color)
            repeat(3) {
                Box(Modifier.weight(1f).height(2.dp).background(color))
                SkeletonBlock(width = 26.dp, height = 22.dp, shape = RoundedCornerShape(5.dp), color = color)
            }
            Box(Modifier.weight(1f).height(2.dp).background(color))
            SkeletonBlock(width = 10.dp, height = 10.dp, shape = CircleShape, color = color)
        }
        Spacer(Modifier.height(14.dp))
        SkeletonBlock(width = 240.dp, height = 12.dp, color = color)
    }
}

/** Esqueleto da lista de paragens de um comboio (hora, ponto na linha e nome). */
@Composable
fun SkeletonStops(rows: Int = 6, color: Color = skeletonColor()) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(rows) { i ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(width = 44.dp, height = 16.dp, color = color)
                Spacer(Modifier.width(14.dp))
                SkeletonBlock(width = 12.dp, height = 12.dp, shape = CircleShape, color = color)
                Spacer(Modifier.width(14.dp))
                SkeletonBlock(width = if (i % 2 == 0) 160.dp else 120.dp, height = 16.dp, color = color)
            }
        }
    }
}

/**
 * Botão de atualizar: o ícone roda ao carregar e continua a rodar enquanto [refreshing];
 * quando termina, acaba a volta em vez de parar a meio.
 */
@Composable
fun RefreshButton(refreshing: Boolean, onClick: () -> Unit) {
    val angle = remember { androidx.compose.animation.core.Animatable(0f) }
    val current by androidx.compose.runtime.rememberUpdatedState(refreshing)
    var taps by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val handledTaps = remember { intArrayOf(0) }
    androidx.compose.runtime.LaunchedEffect(taps, refreshing) {
        val tapped = taps != handledTaps[0]
        handledTaps[0] = taps
        if (!tapped && !refreshing) {
            // Acaba a volta em curso.
            val end = kotlin.math.ceil(angle.value / 360f) * 360f
            if (end != angle.value) angle.animateTo(end, androidx.compose.animation.core.tween(400))
            angle.snapTo(0f)
            return@LaunchedEffect
        }
        do {
            angle.animateTo(angle.value + 360f, androidx.compose.animation.core.tween(800, easing = androidx.compose.animation.core.LinearEasing))
        } while (current)
        angle.snapTo(0f)
    }
    IconButton(onClick = { taps++; onClick() }) {
        Icon(
            Icons.Outlined.Refresh,
            contentDescription = if (refreshing) "A atualizar" else "Atualizar",
            modifier = Modifier.graphicsLayer { rotationZ = angle.value },
        )
    }
}
