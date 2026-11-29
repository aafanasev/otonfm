package net.afanasev.otonfm.common.ui.style

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The red of the logo's dot and the play button. */
val BrandRed = Color(0xFFCD0200)

/**
 * [BrandRed] made lighter for the dark theme's `primary`. On near-black, [BrandRed] is too dark
 * for text and thin lines (about 3:1); this tone gives about 5:1 and still carries white icons.
 */
val BrandRedBright = Color(0xFFFF4033)

@Immutable
data class CustomColorsPalette(
    val previewBackground: Color = Color.Unspecified,
)

val LocalCustomColorsPalette = staticCompositionLocalOf { CustomColorsPalette() }

val LightCustomColorsPalette = CustomColorsPalette(
    previewBackground = Color.White,
)

val DarkCustomColorsPalette = CustomColorsPalette(
    previewBackground = Color.DarkGray,
)

// Credits: https://github.com/androsovm/otonfm/blob/main/Oton.FM/YakutiaGradients.swift
val UserNameColors = listOf(
    Color(0xFFF27A38), // warm orange
    Color(0xFFD9A6D9), // soft purple
    Color(0xFF80ADD9), // sky blue
    Color(0xFFF28533), // amber
    Color(0xFF33CCE6), // cyan
    Color(0xFFD99A4D), // golden
    Color(0xFF1ABF73), // emerald
    Color(0xFFF24073), // rose
)

val BACKGROUND_GRADIENTS: List<List<Color>> = listOf(
    // Северное сияние над Якутией
    listOf(Color(0xFF264CB2), Color(0xFF663080)),
    // Закат над Якутском
    listOf(Color(0xFFF27A38), Color(0xFF4D1E4D)),
    // Сумерки в якутской тайге
    listOf(Color(0xFF392759), Color(0xFF664080)),
    // Рассвет над рекой Лена
    listOf(Color(0xFF80ADE6), Color(0xFF265999)),
    // Зимняя Лена в сумерках
    listOf(Color(0xFF1F263F), Color(0xFF394267)),
    // Самоцветы Якутии
    listOf(Color(0xFF592380), Color(0xFFA42666)),
    // Летний вечер в Якутии
    listOf(Color(0xFFD9994D), Color(0xFF803324)),
    // Полярная звезда в ясную ночь
    listOf(Color(0xFF331966), Color(0xFF663399)),
    // Зимнее утро в Якутии
    listOf(Color(0xFFD9E6F2), Color(0xFF99BFE6)),
    // Лиловый вечер на Лене
    listOf(Color(0xFF483359), Color(0xFF732680)),
    // Древние легенды якутов
    listOf(Color(0xFF40334C), Color(0xFF664C73)),
    // Янтарный закат над тундрой
    listOf(Color(0xFFF28333), Color(0xFF99330D)),
    // Зимняя тайга в снегу
    listOf(Color(0xFF264059), Color(0xFF4D6673)),
    // Кристаллы якутского льда
    listOf(Color(0xFF4D3399), Color(0xFF8052A6)),
    // Звездное небо Якутии
    listOf(Color(0xFF1F2673), Color(0xFF40188C)),
    // Цветение весны в долине Туймаада
    listOf(Color(0xFFD9A6D9), Color(0xFF8040A6)),
    // Ночь Эпоса Олонхо
    listOf(Color(0xFF592066), Color(0xFF80268C)),
    // Алмазное небо Якутии
    listOf(Color(0xFF335080), Color(0xFF5C7399)),
    // Летняя тундра в цвету
    listOf(Color(0xFF33665A), Color(0xFF599173)),
    // Осенние краски Якутии
    listOf(Color(0xFFB2331A), Color(0xFFE6994D)),

    // Якутский луг в разгар лета
    listOf(Color(0xFF19BF73), Color(0xFF99F233)),
    // Полуночное солнце в Якутии
    listOf(Color(0xFFF2C733), Color(0xFFF27F4D)),
    // Голубые озёра Якутии
    listOf(Color(0xFF33CCE6), Color(0xFF1A73CC)),
    // Яркие цветы якутской тундры
    listOf(Color(0xFFF24273), Color(0xFFF29926)),
    // Праздник Ысыах в разгар лета
    listOf(Color(0xFFB3F28C), Color(0xFF26994D))
)
// Winter background scenes (player/ui/components/background/winter). Sky lists go from top to bottom.

// Снегопад в тайге
val SnowfallSky = listOf(Color(0xFF1B2A3A), Color(0xFF3F5A68))
// Метель
val BlizzardSky = listOf(Color(0xFF4A5663), Color(0xFF141C2B))
// Полярная ночь
val PolarNightSky = listOf(Color(0xFF04060D), Color(0xFF0B1330), Color(0xFF1A2752))
// Северное сияние
val AuroraSky = listOf(Color(0xFF02040B), Color(0xFF061527), Color(0xFF0C2A3A))
val AuroraGreen = Color(0xFF3DF5A6)
val AuroraMint = Color(0xFF8AF5D0)
val AuroraViolet = Color(0xFFB06CF5)
// Алмазная пыль
val DiamondDustSky = listOf(Color(0xFF3F74AA), Color(0xFF1C3F78), Color(0xFF0D2148))
val IceGlint = Color(0xFFEAF6FF)
// Сумерки над Леной
val LenaTwilightSky = listOf(Color(0xFF1F1636), Color(0xFF55386C), Color(0xFFC97E94))
val FarTaiga = Color(0xFF4A2F5C)
val NearTaiga = Color(0xFF140D20)
// Морозное утро
val FrostyMorningSky = listOf(Color(0xFF7FA8D4), Color(0xFFA9C6E2), Color(0xFF3E6597))
val MorningSun = Color(0xFFFFF3DC)
