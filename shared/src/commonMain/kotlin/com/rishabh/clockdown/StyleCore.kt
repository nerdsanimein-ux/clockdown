package com.rishabh.clockdown

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.pow

// How an event looks: its colour, emoji and progress style, and the words for time left. Shared by both apps.

/** The class defaults the user picked in Settings (colour, progress style). Each app fills it from its own storage. */
object ClassDefaults {
    var version by mutableIntStateOf(0)
        private set
    var classColor: Int? = null; private set
    var classProgress: Int? = null; private set

    fun update(color: Int?, progress: Int?) { classColor = color; classProgress = progress; version++ }
}

private const val HOUR = 3_600_000L
private const val DAYS = 24 * HOUR

private fun Event.hash() = if (source == AMIZONE) courseCode.hashCode() else id

/**
 * The event's own colour, else (for classes) the user's class default, else a stable pick: a course keeps one colour all
 * week, a timer keeps its own. Reading [ClassDefaults.version] makes composables redraw when the class default changes.
 */
fun Event.colorIndex(): Int {
    ClassDefaults.version
    val chosen = colorIdx ?: if (source == AMIZONE) ClassDefaults.classColor else null
    return chosen?.coerceIn(0, PALETTE_SIZE - 1) ?: hash().mod(PALETTE_SIZE)
}

/** 0 = ring, 1 = dots, 2 = bars, 3 = none. Same rule as [colorIndex]. */
fun Event.styleIndex(): Int {
    ClassDefaults.version
    val chosen = progressStyle ?: if (source == AMIZONE) ClassDefaults.classProgress else null
    return chosen?.coerceIn(0, 3) ?: (hash() + 1).mod(3)
}

val EMOJIS = listOf(
    "⏰", "📌", "🎓", "📚", "🧠", "💻", "📊", "🎯", "🚀", "🌱",
    "🎉", "🎂", "🏖️", "✈️", "🏋️", "🏃", "🍕", "🎬", "🎮", "🎵",
    "💼", "🩺", "💊", "🛒", "📞", "❤️", "🏠", "🚗", "⚽", "📷",
    "💡", "🔥", "⭐", "🎁", "🧘", "🍽️", "🌙", "☕", "📝", "🗓️",
)

/**
 * Word beginnings that suggest an emoji for a class, for any course of study (not one person's timetable).
 * Matched at the start of a word, so "ART" would not fire inside "PARTNERSHIP"; the first match wins.
 */
private val SUBJECT_EMOJI: List<Pair<List<String>, String>> = listOf(
    listOf("COMPUT", "PROGRAM", "SOFTWARE", "INTERNET", "WEB", "DATA", "CODING", "ALGORITHM", "INFORMATION", "NETWORK", "CYBER") to "💻",
    listOf("MATH", "CALCUL", "ALGEBRA", "STATISTIC", "PROBABIL", "GEOMETR") to "📐",
    listOf("PHYSIC", "MECHANIC", "THERMO", "OPTICS", "QUANTUM") to "⚛️",
    listOf("CHEM") to "🧪",
    listOf("BIO", "LIFE SCIENCE", "GENETIC", "ZOOLOG", "BOTAN", "MICROBI") to "🧬",
    listOf("ACCOUNT", "FINANC", "ECONOMIC", "BANK", "AUDIT", "TAX", "INVEST") to "📊",
    listOf("MARKET", "BRAND", "ADVERTIS", "SALES", "CONSUMER") to "📣",
    listOf("ENTREPRENEUR", "STARTUP", "INNOVAT", "VENTURE") to "🚀",
    listOf("MANAGEMENT", "LEADERSHIP", "STRATEG", "ORGANI", "HUMAN RESOURCE", "OPERATIONS") to "🧭",
    listOf("COMMUNICATION", "ENGLISH", "LANGUAGE", "LITERATURE", "WRITING", "SPEAKING", "HINDI", "PRESENTATION") to "🗣️",
    listOf("ENVIRON", "ECOLOG", "SUSTAINAB", "CLIMATE") to "🌱",
    listOf("LAW", "LEGAL", "POLIT", "CONSTITUTION", "ETHICS") to "⚖️",
    listOf("HISTORY", "CULTURE", "SOCIOLOG", "GEOGRAPH", "SOCIETY") to "🌍",
    listOf("PSYCHOLOG", "BEHAVIOUR", "BEHAVIOR", "SELF", "GOAL", "PERSONALITY", "MINDFUL", "WELLBEING") to "🧠",
    listOf("DESIGN", "DRAWING", "MEDIA", "FILM", "MUSIC", "PHOTOGRAPH", "CREATIVE") to "🎨",
    listOf("LAB", "PRACTICAL", "WORKSHOP", "EXPERIMENT") to "🔬",
    listOf("SPORT", "YOGA", "FITNESS", "PHYSICAL EDUCATION") to "🏃",
    listOf("MEDICAL", "ANATOM", "HEALTH", "NURSING", "PHARMA") to "🩺",
    listOf("ENGINEERING", "CIRCUIT", "ELECTRO", "ELECTRIC", "ROBOT") to "⚙️",
)

private val FALLBACK_EMOJI = listOf("📘", "📗", "📙", "📕", "📓", "🎓")

/** An emoji for the event: the one chosen in the editor, else (for classes) one suggested by the course title, else a pin. */
fun Event.emojiOrDefault(): String = emoji ?: if (source == AMIZONE) {
    val n = name.uppercase()
    SUBJECT_EMOJI.firstOrNull { (words, _) -> words.any { Regex("\\b" + Regex.escape(it)).containsMatchIn(n) } }?.second
        ?: FALLBACK_EMOJI[courseCode.hashCode().mod(FALLBACK_EMOJI.size)] // stable per course, so it doesn't flicker
} else "📌"

/** Display name: the portal sends course names in ALL CAPS, which is shouted at you on every card. */
fun Event.title() = if (source == AMIZONE) titleCase(name) else name



private const val DARK_TEXT = 0xFF1B2B34.toInt()

/** Whichever of dark or white text has the higher contrast ratio on [bg] (WCAG), rather than a luminance guess. */
fun onColor(bg: Int) = if (contrast(DARK_TEXT, bg) >= contrast(WHITE, bg)) DARK_TEXT else WHITE

private const val WHITE = -1 // 0xFFFFFFFF
private fun channel(c: Int) = (c / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
private fun luminance(argb: Int) = 0.2126 * channel(argb shr 16 and 0xFF) + 0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)
/** The WCAG contrast ratio of two opaque colours, the same way Android works it out for the app before. */
private fun contrast(a: Int, b: Int): Double { val la = luminance(a); val lb = luminance(b); return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05) }

fun leftText(ms: Long): String {
    val days = ms / DAYS
    val hours = ms % DAYS / HOUR
    val minutes = ms % HOUR / 60_000
    return when {
        ms <= 0 -> "Now"
        days == 1L -> "1 day left"
        days > 1 -> "$days days left"
        hours > 0 -> "${hours}h ${minutes}m left"
        else -> "${minutes}m left"
    }
}

/** Fills as the event approaches over a 7-day horizon (events don't store a creation time to measure from). */
fun progress(ms: Long) = (1f - ms.toFloat() / (7 * DAYS)).coerceIn(0f, 1f)
