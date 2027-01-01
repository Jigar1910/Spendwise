package com.jigss.spendwise.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// Holds the chosen theme: "system", "light" or "dark", and the chosen colour
object ThemeState {
    var mode by mutableStateOf("system")
    var systemDark by mutableStateOf(true)
    var palette by mutableStateOf(PALETTES.first())

    val isDark: Boolean
        get() = when (mode) {
            "dark" -> true
            "light" -> false
            else -> systemDark
        }

    // An unknown name gives the first one, Emerald
    fun usePalette(key: String?) {
        palette = PALETTES.firstOrNull { it.key == key } ?: PALETTES.first()
    }
}

// One colour theme. "dark" colours are for the dark mode, "light" ones for the light mode.
class Palette(
    val key: String,
    val label: String,
    val darkEdge: Color,     // background, top and bottom
    val darkMiddle: Color,
    val darkPanel: Color,
    val lightTop: Color,
    val lightMiddle: Color,
    val lightBottom: Color,
    val darkStart: Color,    // big cards and the + button
    val darkEnd: Color,
    val lightStart: Color,
    val lightEnd: Color,
    val accent: Color,       // buttons, always with white text
    val darkText: Color,     // coloured text
    val lightText: Color,
    val darkIn: Color,       // money in, in the dark mode
    val lightIn: Color,
    val chart: List<Color>,  // the chart on the home page
    val tints: List<Color>   // icons: 8 colours that fit together
)

val PALETTES = listOf(
    Palette(
        "emerald", "Emerald",
        Color(0xFF07130F), Color(0xFF0B1C16), Color(0xFF10231C),
        Color(0xFFF8FAFC), Color(0xFFF1F7F5), Color(0xFFE8F1EE),
        Color(0xFF0B5F58), Color(0xFF0D9488), Color(0xFF0F766E), Color(0xFF059669),
        Color(0xFF0F766E), Color(0xFF6EE7B7), Color(0xFF0F766E),
        Color(0xFF34D399), Color(0xFF059669),
        listOf(Color(0xFF0F766E), Color(0xFF10B981), Color(0xFF5EEAD4), Color(0xFFF59E0B)),
        listOf(
            Color(0xFF10B981), Color(0xFF0EA5E9), Color(0xFF14B8A6), Color(0xFFF59E0B),
            Color(0xFF0F766E), Color(0xFF22C55E), Color(0xFF06B6D4), Color(0xFF84CC16)
        )
    ),
    Palette(
        "rose", "Rose",
        Color(0xFF170A11), Color(0xFF241019), Color(0xFF301724),
        Color(0xFFFDF9FB), Color(0xFFFCF1F6), Color(0xFFF9E4ED),
        Color(0xFF831843), Color(0xFFBE185D), Color(0xFF9D174D), Color(0xFFDB2777),
        Color(0xFFBE185D), Color(0xFFF9A8D4), Color(0xFFBE185D),
        Color(0xFFC4B5FD), Color(0xFF7C3AED),
        listOf(Color(0xFFDB2777), Color(0xFFF472B6), Color(0xFFFBCFE8), Color(0xFFC084FC)),
        listOf(
            Color(0xFFEC4899), Color(0xFFC084FC), Color(0xFFF472B6), Color(0xFFE879A6),
            Color(0xFFDB2777), Color(0xFFA855F7), Color(0xFFE879F9), Color(0xFFD9688F)
        )
    ),
    Palette(
        "lavender", "Lavender",
        Color(0xFF0F0A1A), Color(0xFF181028), Color(0xFF211735),
        Color(0xFFFAF9FD), Color(0xFFF5F1FC), Color(0xFFECE6F9),
        Color(0xFF4C1D95), Color(0xFF7C3AED), Color(0xFF5B21B6), Color(0xFF7C3AED),
        Color(0xFF6D28D9), Color(0xFFC4B5FD), Color(0xFF6D28D9),
        Color(0xFFC4B5FD), Color(0xFF6D28D9),
        listOf(Color(0xFF7C3AED), Color(0xFFA78BFA), Color(0xFFDDD6FE), Color(0xFFF0ABFC)),
        listOf(
            Color(0xFF8B5CF6), Color(0xFFC084FC), Color(0xFFA78BFA), Color(0xFFE879F9),
            Color(0xFF7C3AED), Color(0xFFB48AE8), Color(0xFFD07AE0), Color(0xFF9D7BEA)
        )
    ),
    Palette(
        "wine", "Wine",
        Color(0xFF14070C), Color(0xFF210C14), Color(0xFF2D121C),
        Color(0xFFFDF9FA), Color(0xFFFAF0F3), Color(0xFFF4E1E7),
        Color(0xFF4A0D22), Color(0xFF8E1F45), Color(0xFF6B1230), Color(0xFF9F2A52),
        Color(0xFF8E1F45), Color(0xFFF2A9C0), Color(0xFF8E1F45),
        Color(0xFFD8B4FE), Color(0xFF86198F),
        listOf(Color(0xFFA8325C), Color(0xFFD9789A), Color(0xFFF3CBD8), Color(0xFFB57EDC)),
        listOf(
            Color(0xFFC04A72), Color(0xFFB57EDC), Color(0xFFD9789A), Color(0xFFE08FA8),
            Color(0xFFA8325C), Color(0xFF9D5BB5), Color(0xFFCF6A8C), Color(0xFFB76E99)
        )
    ),
    Palette(
        "mocha", "Mocha",
        Color(0xFF120D0B), Color(0xFF1C1512), Color(0xFF271D18),
        Color(0xFFFCFAF8), Color(0xFFF8F3EF), Color(0xFFF0E7E0),
        Color(0xFF4E342E), Color(0xFF7B5548), Color(0xFF5D4037), Color(0xFF80594B),
        Color(0xFF6F4E42), Color(0xFFE7C9B9), Color(0xFF6F4E42),
        Color(0xFFE7C9B9), Color(0xFF6F4E42),
        listOf(Color(0xFF8B5E4B), Color(0xFFBC8A74), Color(0xFFE6D0C2), Color(0xFFC98B8B)),
        listOf(
            Color(0xFFA9745E), Color(0xFFC98B8B), Color(0xFFBC8A74), Color(0xFFB98068),
            Color(0xFF8B5E4B), Color(0xFFA1807A), Color(0xFFB5838D), Color(0xFF9C7A62)
        )
    ),
    Palette(
        "midnight", "Midnight",
        Color(0xFF050506), Color(0xFF0D0E11), Color(0xFF17191E),
        Color(0xFFF8FAFC), Color(0xFFF1F3F6), Color(0xFFE4E8EE),
        Color(0xFF27303D), Color(0xFF556274), Color(0xFF1E293B), Color(0xFF475569),
        Color(0xFF475569), Color(0xFFCBD5E1), Color(0xFF334155),
        Color(0xFFCBD5E1), Color(0xFF334155),
        listOf(Color(0xFF64748B), Color(0xFF94A3B8), Color(0xFFCBD5E1), Color(0xFF7C7F93)),
        listOf(
            Color(0xFF8290A5), Color(0xFF94A3B8), Color(0xFF7C8AA0), Color(0xFF9A9FB5),
            Color(0xFF64748B), Color(0xFF8B93A7), Color(0xFFA0A8B8), Color(0xFF7C7F93)
        )
    )
)

// Background gradient
val GradientTop: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkEdge else ThemeState.palette.lightTop
val GradientMiddle: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkMiddle else ThemeState.palette.lightMiddle
val GradientBottom: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkEdge else ThemeState.palette.lightBottom

// Cards
val GlassFill: Color
    get() = if (ThemeState.isDark) Color.White.copy(alpha = 0.07f) else Color.White
val GlassBorder: Color
    get() = if (ThemeState.isDark) Color.White.copy(alpha = 0.10f) else Color(0xFFE2E8F0)
val PanelColor: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkPanel else Color.White

// Soft tint used for tracks, chips and dividers
val Overlay: Color
    get() = if (ThemeState.isDark) Color.White else Color(0xFF0F172A)

// Hero card and bottom + button
val BalanceStart: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkStart else ThemeState.palette.lightStart
val BalanceEnd: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkEnd else ThemeState.palette.lightEnd

// Accents
val AccentPurple: Color                // name kept from before, now the chosen colour
    get() = ThemeState.palette.accent
val AccentText: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkText else ThemeState.palette.lightText

// Money in follows the chosen colour (the name is kept from before). Money out is always red.
val IncomeGreen: Color
    get() = if (ThemeState.isDark) ThemeState.palette.darkIn else ThemeState.palette.lightIn
val ExpenseRed: Color
    get() = if (ThemeState.isDark) Color(0xFFF87171) else Color(0xFFEF4444)

// Text (names kept from before: TextWhite is the main text color)
val TextWhite: Color
    get() = if (ThemeState.isDark) Color(0xFFF1F5F9) else Color(0xFF0F172A)
val TextWhiteSoft: Color
    get() = if (ThemeState.isDark) Color.White.copy(alpha = 0.70f) else Color(0xFF0F172A).copy(alpha = 0.62f)