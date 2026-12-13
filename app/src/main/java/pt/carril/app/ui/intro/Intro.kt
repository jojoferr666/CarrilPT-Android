package pt.carril.app.ui.intro

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.carril.app.R
import pt.carril.app.ui.navigation.MainTabs
import kotlin.math.roundToInt

private val SplashBg = Color(0xFF111413)

// ---------------------------------------------------------------- abertura

/**
 * A animação de abertura (res/raw/abertura.mp4). A app já está montada por baixo, por isso os pedidos
 * do Início correm enquanto o vídeo passa. Toque para saltar. Sem som se o utilizador o desligou ou se o
 * telemóvel estiver em silêncio/vibração.
 */
@Composable
fun OpeningVideo(sound: Boolean, onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    var finished by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (finished) 0f else 1f, tween(250), label = "opening", finishedListener = { if (finished) done() })
    LaunchedEffect(Unit) { delay(7_000); finished = true } // nunca fica preso se o vídeo falhar
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }.background(SplashBg)
            .pointerInput(Unit) { detectTapGestures { finished = true } },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        var player: MediaPlayer? = null
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            player = runCatching {
                                MediaPlayer().apply {
                                    setDataSource(ctx, Uri.parse("android.resource://${ctx.packageName}/${R.raw.abertura}"))
                                    setSurface(Surface(st))
                                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                                    if (!sound || silentRinger(ctx)) setVolume(0f, 0f)
                                    setOnPreparedListener { it.start() }
                                    setOnCompletionListener { finished = true }
                                    setOnErrorListener { _, _, _ -> finished = true; true }
                                    prepareAsync()
                                }
                            }.getOrElse { finished = true; null }
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { player?.release(); player = null; return true }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
            // O vídeo é 9:16 com o mesmo fundo da app: ocupa a largura e o resto do ecrã é da mesma cor.
            modifier = Modifier.fillMaxWidth().aspectRatio(1080f / 1920f),
        )
    }
}

private fun silentRinger(ctx: Context): Boolean =
    (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.ringerMode != AudioManager.RINGER_MODE_NORMAL

// ---------------------------------------------------------------- apresentação (primeira abertura)

/** Pedidos vindos do Mais ("Ver apresentação"). */
object IntroRequests {
    private val _onboarding = MutableStateFlow(false)
    val onboarding: StateFlow<Boolean> = _onboarding.asStateFlow()
    fun showOnboarding() { _onboarding.value = true }
    fun consume() { _onboarding.value = false }
}

/** [image] = ecrã da app; sem ecrã, mostra [icon] (para funcionalidades ainda sem captura). */
private data class Slide(val image: Int?, val title: String, val text: String, val icon: androidx.compose.ui.graphics.vector.ImageVector? = null)

private val slides = listOf(
    Slide(R.drawable.onboarding_1, "O estado da ferrovia, agora", "Pesquisa um comboio ou uma estação e vê quantos comboios circulam, os atrasos e os suprimidos. Os alertas da IP e os avisos importantes aparecem no topo."),
    Slide(R.drawable.onboarding_2, "Mapa ao vivo", "Todos os comboios em tempo real. Toca num comboio para ver o percurso que falta e o horário; toca numa estação para as partidas e chegadas."),
    Slide(R.drawable.onboarding_3, "Cada comboio", "Horário resumido à volta de onde vai, atraso, material circulante e posição no mapa. Toca no sino para o seguires com notificações."),
    Slide(R.drawable.onboarding_4, "Estações", "Partidas e chegadas com a hora atualizada, os comboios que já passaram, fotos da estação e a vista de painel."),
    Slide(R.drawable.onboarding_5, "Pontualidade", "Quão pontual é cada comboio, percurso e estação, com dados recolhidos pela CarrilPT."),
    Slide(R.drawable.onboarding_6, "Material circulante", "Que unidade faz cada serviço e o histórico de cada unidade."),
    Slide(null, "Notificações e alertas", "Os alertas da IP assim que são publicados, lembretes das viagens guardadas na véspera e antes da partida, e tudo guardado no sininho do Início.", Icons.Outlined.Notifications),
)

/** Apresentação com ecrãs reais da app. No fim pergunta se o utilizador quer o tutorial. Pode saltar sempre. */
@Composable
fun Onboarding(onFinish: (tutorial: Boolean) -> Unit) {
    val pages = slides.size + 1
    val pager = rememberPagerState { pages }
    val scope = rememberCoroutineScope()
    M3Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onFinish(false) }) { Text("Saltar") }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                if (page < slides.size) SlidePage(slides[page]) else TutorialQuestion(onFinish)
            }
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(pages) { i ->
                        val on = pager.currentPage == i
                        Box(Modifier.size(if (on) 22.dp else 8.dp, 8.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                    }
                }
                if (pager.currentPage < pages - 1) Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Text("Seguinte") }
            }
        }
    }
}

@Composable
private fun SlidePage(s: Slide) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (s.image != null) Image(
            painterResource(s.image), contentDescription = "Ecrã da app: ${s.title}",
            modifier = Modifier.weight(1f).aspectRatio(720f / 1460f).clip(RoundedCornerShape(28.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp)),
            contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
        ) else Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            s.icon?.let { androidx.compose.material3.Icon(it, null, Modifier.size(120.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.height(20.dp))
        Text(s.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(s.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TutorialQuestion(onFinish: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.ic_carril_logo), contentDescription = null, modifier = Modifier.size(140.dp))
        Spacer(Modifier.height(24.dp))
        Text("Queres um tutorial rápido?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Mostramos-te onde está cada coisa na app, passo a passo. Podes vê-lo mais tarde em Mais.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        Button(onClick = { onFinish(true) }, modifier = Modifier.fillMaxWidth()) { Text("Ver tutorial") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { onFinish(false) }, modifier = Modifier.fillMaxWidth()) { Text("Agora não") }
    }
}

// ---------------------------------------------------------------- tutorial (sobre a app verdadeira)

/** Zonas do ecrã que o tutorial pode destacar (registadas com [tutorialTarget]). */
val TutorialTargets = mutableStateMapOf<String, Rect>()
fun Modifier.tutorialTarget(key: String): Modifier = onGloballyPositioned { TutorialTargets[key] = it.boundsInRoot() }

private data class Step(val tab: Int, val target: String?, val title: String, val text: String)

private val steps = listOf(
    Step(0, "home_bell", "Notificações", "O sininho guarda as notificações dos últimos 30 dias: comboios que segues, lembretes das viagens e alertas da IP. As faixas no topo do Início mostram os alertas e avisos novos; o X fecha-as."),
    Step(0, "home_search", "Pesquisa", "Procura um comboio pelo número, uma estação, ou escolhe Percurso para ver as viagens entre duas estações, com transbordos."),
    Step(0, "home_network", "Agora na rede", "Comboios a circular, atrasados e suprimidos, atualizados a cada poucos segundos. Toca num número para ver a lista."),
    Step(1, "nav_1", "Pontualidade", "Atrasos agora na rede e o histórico: por serviço, hora, dia da semana, estação e percurso."),
    Step(2, "nav_2", "Mapa", "Todos os comboios ao vivo. Toca num comboio: o percurso fica destacado e, ao deslizar a vinheta para cima, vês o horário. Toca numa estação para as partidas e chegadas."),
    Step(3, "nav_3", "Viagens", "As viagens que guardaste e a que estás a seguir, com o estado dos transbordos."),
    Step(4, "nav_4", "Mais", "Favoritos, ocorrências, material circulante, definições (alertas da IP, lembretes) e, no fundo, as atualizações da app."),
    Step(0, null, "Seguir um comboio", "Na página de um comboio, toca no sino: recebes notificações em cada estação e quando o atraso aumenta."),
)

object Tutorial {
    private val _step = MutableStateFlow<Int?>(null)
    val step: StateFlow<Int?> = _step.asStateFlow()
    fun start() { _step.value = 0 }
    fun next() { _step.value = _step.value?.let { if (it + 1 < steps.size) it + 1 else null } }
    fun stop() { _step.value = null }
}

@Composable
fun TutorialOverlay() {
    val current by Tutorial.step.collectAsState()
    val i = current ?: return
    val step = steps[i]
    LaunchedEffect(i) { MainTabs.select(step.tab) }
    val target = step.target?.let { TutorialTargets[it] }
    val density = LocalDensity.current
    val primary = MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(i) { detectTapGestures { } }) {
        val pad = with(density) { 8.dp.toPx() }
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = 0.72f))
            if (target != null) {
                val r = Rect(target.left - pad, target.top - pad, target.right + pad, target.bottom + pad)
                drawRoundRect(Color.Transparent, Offset(r.left, r.top), Size(r.width, r.height), CornerRadius(24.dp.toPx()), blendMode = BlendMode.Clear)
                drawRoundRect(primary, Offset(r.left, r.top), Size(r.width, r.height), CornerRadius(24.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
            }
        }
        // the card goes on the side of the screen away from the highlighted area
        val screenH = with(density) { maxHeight.toPx() }
        val below = target == null || target.center.y < screenH / 2
        val y = when {
            target == null -> screenH * 0.35f
            below -> target.bottom + with(density) { 24.dp.toPx() }
            else -> target.top - with(density) { 236.dp.toPx() }
        }
        M3Surface(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).offset { IntOffset(0, y.roundToInt()) },
            shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp,
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("${i + 1} de ${steps.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Text(step.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(step.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { Tutorial.stop() }) { Text("Saltar") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { Tutorial.next() }) { Text(if (i + 1 < steps.size) "Seguinte" else "Terminar") }
                }
            }
        }
    }
}
