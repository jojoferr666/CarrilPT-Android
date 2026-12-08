package pt.carril.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.carril.app.R
import pt.carril.app.data.model.FleetCatalog
import pt.carril.app.data.model.FleetUnit

private val ImageHeight = 40.dp

/** Imagens laterais do material circulante (res/drawable-nodpi). */
@DrawableRes
fun trainImageRes(key: String?): Int? = when (key) {
    "cpa4000" -> R.drawable.train_cpa4000
    "ute2240" -> R.drawable.train_ute2240
    "uqe2300" -> R.drawable.train_uqe2300
    "uqe3250" -> R.drawable.train_uqe3250
    "ume3400" -> R.drawable.train_ume3400
    "uqe3500_cp" -> R.drawable.train_uqe3500_cp
    "uqe3500_fertagus" -> R.drawable.train_uqe3500_fertagus
    "utd592" -> R.drawable.train_utd592
    "udd0450_azul" -> R.drawable.train_udd0450_azul
    "udd0350" -> R.drawable.train_udd0350
    "udd9630" -> R.drawable.train_udd9630
    "loc5600_corail" -> R.drawable.train_loc5600_corail
    "loc5600_sorefame" -> R.drawable.train_loc5600_sorefame
    "loc2600_arco" -> R.drawable.train_loc2600_arco
    "loc1400_douro" -> R.drawable.train_loc1400_douro
    "udd0450_amarela" -> R.drawable.train_udd0450_amarela
    "uqe2400" -> R.drawable.train_uqe2400
    "uqe3150" -> R.drawable.train_uqe3150
    "loc5600_arco" -> R.drawable.train_loc5600_arco
    "loc2600_corail" -> R.drawable.train_loc2600_corail
    "loc2600_sorefame" -> R.drawable.train_loc2600_sorefame
    "loc2600_schindler" -> R.drawable.train_loc2600_schindler
    "loc2600v_arco" -> R.drawable.train_loc2600v_arco
    "loc1400" -> R.drawable.train_loc1400
    "loc1400_azul" -> R.drawable.train_loc1400_azul
    "loc1400_azul_carr" -> R.drawable.train_loc1400_azul_carr
    "historico" -> R.drawable.train_historico
    "socorro" -> R.drawable.train_socorro
    "vapor" -> R.drawable.train_vapor
    "ip_inspecao" -> R.drawable.train_ip_inspecao
    "medway1400" -> R.drawable.train_medway1400
    "medway1900" -> R.drawable.train_medway1900
    "medway1900_vagoes" -> R.drawable.train_medway1900_vagoes
    "medway1900_misc" -> R.drawable.train_medway1900_misc
    "medway4700" -> R.drawable.train_medway4700
    "medway4700_altos" -> R.drawable.train_medway4700_altos
    "medway4700_carros" -> R.drawable.train_medway4700_carros
    "medway4700_cimento" -> R.drawable.train_medway4700_cimento
    "medway4700_contentores" -> R.drawable.train_medway4700_contentores
    "medway4700_dupla" -> R.drawable.train_medway4700_dupla
    "medway4700_fueiros" -> R.drawable.train_medway4700_fueiros
    "medway4700_madeira" -> R.drawable.train_medway4700_madeira
    "medway4700_plataforma" -> R.drawable.train_medway4700_plataforma
    "medway4700_tremonha" -> R.drawable.train_medway4700_tremonha
    "medway4700_vagoes" -> R.drawable.train_medway4700_vagoes
    "medway4700_vazio" -> R.drawable.train_medway4700_vazio
    "medway5000" -> R.drawable.train_medway5000
    "medway5000_contentores" -> R.drawable.train_medway5000_contentores
    "medway5000_fueiros" -> R.drawable.train_medway5000_fueiros
    "medway5000_madeira" -> R.drawable.train_medway5000_madeira
    "medway5000_misc" -> R.drawable.train_medway5000_misc
    "medway5000_vagoes" -> R.drawable.train_medway5000_vagoes
    "medway5600_vagoes" -> R.drawable.train_medway5600_vagoes
    "medway5600_altos" -> R.drawable.train_medway5600_altos
    "medway5600_cimento" -> R.drawable.train_medway5600_cimento
    "medway5600_contentores" -> R.drawable.train_medway5600_contentores
    "medway5600_tremonha" -> R.drawable.train_medway5600_tremonha
    "captrain1550" -> R.drawable.train_captrain1550
    "captrain1550_carros" -> R.drawable.train_captrain1550_carros
    "captrain1550_contentores" -> R.drawable.train_captrain1550_contentores
    "captrain1550_plataforma" -> R.drawable.train_captrain1550_plataforma
    "captrain1550_vazio" -> R.drawable.train_captrain1550_vazio
    "captrain6000" -> R.drawable.train_captrain6000
    "captrain6000_amoniaco" -> R.drawable.train_captrain6000_amoniaco
    "captrain6000_contentores" -> R.drawable.train_captrain6000_contentores
    "captrain6000_fueiros" -> R.drawable.train_captrain6000_fueiros
    "captrain6000_jetfuel" -> R.drawable.train_captrain6000_jetfuel
    "captrain6000_madeira" -> R.drawable.train_captrain6000_madeira
    "captrain6000_tramesa" -> R.drawable.train_captrain6000_tramesa
    "takargo_cimento" -> R.drawable.train_takargo_cimento
    "takargo_contentores" -> R.drawable.train_takargo_contentores
    "takargo_fueiros" -> R.drawable.train_takargo_fueiros
    "takargo_madeira" -> R.drawable.train_takargo_madeira
    "continental" -> R.drawable.train_continental
    else -> null
}

/**
 * Composição animada: as imagens das unidades entram pela direita como um comboio a chegar,
 * e por baixo de cada uma aparece o modelo e o número da unidade.
 */
@Composable
fun TrainComposition(
    units: List<String>,
    agencyId: String,
    @Suppress("UNUSED_PARAMETER") accent: Color,
    modifier: Modifier = Modifier,
    routeHint: String = "",
    onUnitClick: ((String) -> Unit)? = null,
) {
    if (units.isEmpty()) return
    val fleet = remember(units, agencyId, routeHint) { units.map { FleetCatalog.identify(it, agencyId, routeHint) } }
    FleetComposition(fleet, accent, modifier, onUnitClick)
}

/** Igual a [TrainComposition], a partir de unidades já identificadas (ex.: composição típica). */
@Composable
fun FleetComposition(
    fleet: List<FleetUnit>,
    @Suppress("UNUSED_PARAMETER") accent: Color,
    modifier: Modifier = Modifier,
    onUnitClick: ((String) -> Unit)? = null,
) {
    val shown = fleet.filter { trainImageRes(it.model.image) != null }
    if (shown.isEmpty()) return
    val density = LocalDensity.current
    val progress = remember(shown) { Animatable(0f) }
    LaunchedEffect(shown) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 1400, easing = FastOutSlowInEasing))
    }

    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        val travelPx = with(density) { (maxWidth + 24.dp).toPx() }
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .graphicsLayer { translationX = (1f - progress.value) * travelPx },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            shown.forEach { unit ->
                UnitImage(
                    unit = unit,
                    onClick = if (unit.raw.isBlank()) null else onUnitClick?.let { cb -> { cb(unit.raw) } },
                )
            }
        }
    }
}

@Composable
private fun UnitImage(unit: FleetUnit, onClick: (() -> Unit)?) {
    val res = trainImageRes(unit.model.image) ?: return
    val bitmap: ImageBitmap = ImageBitmap.imageResource(res)
    val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
    Column(
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = "${unit.model.name}" + if (unit.number.isNotBlank()) ", unidade ${unit.number}" else "" },
        horizontalAlignment = Alignment.Start,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillHeight,
            filterQuality = FilterQuality.High,
            modifier = Modifier.height(ImageHeight).width(ImageHeight * aspect),
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.padding(start = 2.dp), verticalAlignment = Alignment.Bottom) {
            Text(unit.model.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            if (unit.number.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(unit.number, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (unit.note != null) {
            Text(unit.note, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Desenho lateral de um modelo, à altura [height] (sem nome nem número). Nada se não houver desenho. */
@Composable
fun UnitDrawing(model: pt.carril.app.data.model.TrainModel, height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val res = trainImageRes(model.image) ?: return
    val bitmap: ImageBitmap = ImageBitmap.imageResource(res)
    val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
    Image(
        bitmap = bitmap,
        contentDescription = model.name,
        contentScale = ContentScale.FillHeight,
        // Quando não cabe toda, mostra-se a parte da esquerda (a frente do comboio).
        alignment = Alignment.CenterStart,
        filterQuality = FilterQuality.High,
        modifier = modifier.height(height).width(height * aspect),
    )
}

/** Mantido por compatibilidade com ecrãs que só passam a lista de unidades. */
@Composable
fun CompositionSection(
    units: List<String>,
    agencyId: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onUnitClick: ((String) -> Unit)? = null,
) = TrainComposition(units, agencyId, accent, modifier.padding(vertical = 4.dp), onUnitClick = onUnitClick)
