package dev.natiyoni.tena.core

import kotlinx.serialization.Serializable

@Serializable
enum class SkinPinch { NORMAL, SLOW, VERY_SLOW }

/** What the health worker saw. `null` means "not measured", which is different from "normal". */
@Serializable
data class Assessment(
    val ageMonths: Int,
    val unableToDrink: Boolean = false,
    val vomitsEverything: Boolean = false,
    val convulsions: Boolean = false,
    val lethargicOrUnconscious: Boolean = false,
    val cough: Boolean = false,
    val breathsPerMinute: Int? = null,
    val chestIndrawing: Boolean = false,
    val stridorWhenCalm: Boolean = false,
    /** Null when the child has no diarrhoea. */
    val diarrhoeaDays: Int? = null,
    val bloodInStool: Boolean = false,
    val sunkenEyes: Boolean = false,
    val restless: Boolean = false,
    val drinksEagerly: Boolean = false,
    val drinksPoorly: Boolean = false,
    val skinPinch: SkinPinch = SkinPinch.NORMAL,
    val feverReported: Boolean = false,
    val feverDays: Int? = null,
    val temperatureC: Double? = null,
    val stiffNeck: Boolean = false,
    val muacMm: Int? = null,
    val oedemaBothFeet: Boolean = false,
)

/** Declared from least to most pressing, so the highest finding decides the level. */
@Serializable
enum class Level { HOME_CARE, FOLLOW_UP, SAME_DAY, INCOMPLETE, URGENT_REFERRAL, AGE_NOT_COVERED }

/** [guidanceId] points at the passage in shared/guidance.json that the rule comes from. */
@Serializable
enum class Finding(val level: Level, val guidanceId: String) {
    UNABLE_TO_DRINK(Level.URGENT_REFERRAL, "danger-signs"),
    VOMITS_EVERYTHING(Level.URGENT_REFERRAL, "danger-signs"),
    CONVULSIONS(Level.URGENT_REFERRAL, "danger-signs"),
    LETHARGIC_OR_UNCONSCIOUS(Level.URGENT_REFERRAL, "danger-signs"),
    STRIDOR_WHEN_CALM(Level.URGENT_REFERRAL, "cough-classification"),
    SEVERE_DEHYDRATION(Level.URGENT_REFERRAL, "dehydration"),
    FEVER_WITH_STIFF_NECK(Level.URGENT_REFERRAL, "fever"),
    FEVER_OVER_7_DAYS(Level.URGENT_REFERRAL, "fever"),
    BREATHS_NOT_COUNTED(Level.INCOMPLETE, "fast-breathing"),
    FAST_BREATHING(Level.SAME_DAY, "fast-breathing"),
    CHEST_INDRAWING(Level.SAME_DAY, "cough-classification"),
    SOME_DEHYDRATION(Level.SAME_DAY, "dehydration"),
    PERSISTENT_DIARRHOEA(Level.SAME_DAY, "long-diarrhoea"),
    BLOOD_IN_STOOL(Level.SAME_DAY, "long-diarrhoea"),
    FEVER(Level.SAME_DAY, "fever"),
    SEVERE_MALNUTRITION(Level.SAME_DAY, "muac"),
    MODERATE_MALNUTRITION(Level.FOLLOW_UP, "muac"),
}

@Serializable
data class TriageResult(val level: Level, val findings: List<Finding>)

/**
 * Fixed rules, never a language model. The same cases (shared/triage-cases.json) run against this
 * code and against the server's copy, so the two cannot drift apart unnoticed.
 */
fun triage(a: Assessment): TriageResult {
    if (a.ageMonths !in 2..59) return TriageResult(Level.AGE_NOT_COVERED, emptyList())

    val found = buildList {
        if (a.unableToDrink) add(Finding.UNABLE_TO_DRINK)
        if (a.vomitsEverything) add(Finding.VOMITS_EVERYTHING)
        if (a.convulsions) add(Finding.CONVULSIONS)
        if (a.lethargicOrUnconscious) add(Finding.LETHARGIC_OR_UNCONSCIOUS)

        if (a.cough) {
            val fast = if (a.ageMonths < 12) 50 else 40
            when {
                a.breathsPerMinute == null -> add(Finding.BREATHS_NOT_COUNTED)
                a.breathsPerMinute >= fast -> add(Finding.FAST_BREATHING)
            }
            if (a.chestIndrawing) add(Finding.CHEST_INDRAWING)
            if (a.stridorWhenCalm) add(Finding.STRIDOR_WHEN_CALM)
        }

        if (a.diarrhoeaDays != null) {
            val severe = listOf(
                a.lethargicOrUnconscious, a.sunkenEyes, a.unableToDrink || a.drinksPoorly,
                a.skinPinch == SkinPinch.VERY_SLOW,
            ).count { it }
            val some = listOf(a.restless, a.sunkenEyes, a.drinksEagerly, a.skinPinch != SkinPinch.NORMAL).count { it }
            if (severe >= 2) add(Finding.SEVERE_DEHYDRATION) else if (some >= 2) add(Finding.SOME_DEHYDRATION)
            if (a.diarrhoeaDays >= 14) add(Finding.PERSISTENT_DIARRHOEA)
            if (a.bloodInStool) add(Finding.BLOOD_IN_STOOL)
        }

        if (a.feverReported || (a.temperatureC ?: 0.0) >= 37.5) {
            add(Finding.FEVER)
            if (a.stiffNeck) add(Finding.FEVER_WITH_STIFF_NECK)
            if ((a.feverDays ?: 0) > 7) add(Finding.FEVER_OVER_7_DAYS)
        }

        val muac = a.muacMm.takeIf { a.ageMonths >= 6 }
        if (a.oedemaBothFeet || (muac != null && muac < 115)) add(Finding.SEVERE_MALNUTRITION)
        else if (muac != null && muac < 125) add(Finding.MODERATE_MALNUTRITION)
    }

    return TriageResult(found.maxOfOrNull { it.level } ?: Level.HOME_CARE, found.sortedByDescending { it.level })
}
