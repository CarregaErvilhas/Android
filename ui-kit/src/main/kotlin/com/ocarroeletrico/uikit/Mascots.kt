package com.ocarroeletrico.uikit

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image

/**
 * The nine mascots of the brand's `grupo/` folder (SVG), generated as Android vectors by
 * `scripts/svg-to-vector.py`.
 * They are brands, outside the MIT licence (see `brand/MASCOTES.md`). The Panoramax logo (`pano`) is
 * not one of ours and is not in this list.
 */
enum class Mascot(val res: Int, val altPt: String, val altEn: String, val accent: SiteAccent) {
    Carro(
        R.drawable.mascot_carro,
        "O carrinho repórter d'O Carro Elétrico, cor de laranja, com chapéu de imprensa e microfone",
        "O Carro Elétrico's little reporter car, orange, with a press hat and a microphone",
        BrandPalette.carro,
    ),
    Ohmigo(
        R.drawable.mascot_ohmigo,
        "O Ohmi, a ficha verde com cara do ohmigo",
        "Ohmi, ohmigo's green plug with a face",
        BrandPalette.ohmigo,
    ),
    Voltaria(
        R.drawable.mascot_voltaria,
        "O livro azul do Voltaria, com um raio na capa",
        "Voltaria's blue book, with a lightning bolt on the cover",
        BrandPalette.voltaria,
    ),
    Nap(
        R.drawable.mascot_nap,
        "O pino de mapa azul do Postos PT, com cara e um raio",
        "Postos PT's blue map pin, with a face and a lightning bolt",
        BrandPalette.nap,
    ),
    Oop(
        R.drawable.mascot_oop,
        "O Pic, a ficha Type 2 cor de âmbar do olh'o'posto, com uma objetiva e um flash",
        "Pic, olh'o'posto's amber Type 2 plug, with a lens and a flash",
        BrandPalette.oop,
    ),
    Renovaveis(
        R.drawable.mascot_renovaveis,
        "O galo cata-vento do Renováveis, branco de contorno preto, com a cauda feita de painéis solares, uma bateria com raio na barriga e água a correr em baixo",
        "The Renováveis weathercock, white with a black outline, with a tail made of solar panels, a battery with a lightning bolt on its belly and flowing water underneath",
        BrandPalette.renovaveis,
    ),
    Cabosolto(
        R.drawable.mascot_cabosolto,
        "O cabo de carregamento do Cabo Solto, verde-petróleo, com uma bússola numa mão e a ficha solta na outra",
        "Cabo Solto's petrol-teal charging cable, with a compass in one hand and a loose plug in the other",
        BrandPalette.cabosolto,
    ),
    Ceme(
        R.drawable.mascot_ceme,
        "A mascote do Comparador CEME, uma calculadora cor-de-rosa com um raio no ecrã",
        "The EV Tariff Comparison mascot, a pink calculator with a lightning bolt on its screen",
        BrandPalette.ceme,
    ),
    Ampere(
        R.drawable.mascot_ampere,
        "A caixa de arquivo roxa do AmpereArchive, de óculos e com um cronómetro",
        "AmpereArchive's purple archive box, with glasses and a stopwatch",
        BrandPalette.ampere,
    ),
    Lince(
        R.drawable.mascot_lince,
        "O Lince, a mascote da app O Carro Elétrico, um lince ibérico elétrico dourado com um raio na testa, coleira com ficha e cauda-raio nas cores do grupo",
        "Lince, the O Carro Elétrico app mascot, a golden electric Iberian lynx with a lightning bolt on its forehead, a plug collar and a rainbow lightning tail",
        BrandPalette.lince,
    );

    fun alt(pt: Boolean): String = if (pt) altPt else altEn
}

/** The 56–76 dp sizes the mascots may take: never smaller, never squashed by a narrow row. */
object MascotSize {
    val Small: Dp = 56.dp
    val Medium: Dp = 64.dp
    val Large: Dp = 76.dp
}

/**
 * A mascot at [size] (56–76 dp). Uses `requiredSize`, so a tight parent cannot shrink it; give it
 * room or let the parent scroll. Decorative uses pass [decorative] = true (the text next to it already says it).
 */
@Composable
fun MascotImage(
    mascot: Mascot,
    size: Dp = MascotSize.Medium,
    modifier: Modifier = Modifier,
    decorative: Boolean = false,
) {
    val pt = LocalConfiguration.current.locales[0].language == "pt"
    val safeSize = size.coerceIn(MascotSize.Small, MascotSize.Large)
    val desc = if (decorative) null else mascot.alt(pt)
    Image(
        painter = painterResource(mascot.res),
        contentDescription = desc,
        contentScale = ContentScale.Fit,
        modifier = modifier.requiredSize(safeSize),
    )
}

/** A small monochrome icon used inside buttons or navigation items, hidden from TalkBack when a label is present. */
@Composable
fun BrandIcon(res: Int, contentDescription: String?, tint: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(res),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier
            .size(24.dp)
            .semantics {
                role = Role.Image
                if (contentDescription != null) this.contentDescription = contentDescription
            },
    )
}
