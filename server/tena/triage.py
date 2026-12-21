"""Server copy of core/.../Triage.kt. Both run against shared/triage-cases.json."""

from enum import IntEnum
from typing import Literal

from pydantic import BaseModel, ConfigDict


class Level(IntEnum):
    HOME_CARE = 0
    FOLLOW_UP = 1
    SAME_DAY = 2
    INCOMPLETE = 3
    URGENT_REFERRAL = 4
    AGE_NOT_COVERED = 5


FINDINGS: dict[str, Level] = {
    "UNABLE_TO_DRINK": Level.URGENT_REFERRAL,
    "VOMITS_EVERYTHING": Level.URGENT_REFERRAL,
    "CONVULSIONS": Level.URGENT_REFERRAL,
    "LETHARGIC_OR_UNCONSCIOUS": Level.URGENT_REFERRAL,
    "STRIDOR_WHEN_CALM": Level.URGENT_REFERRAL,
    "SEVERE_DEHYDRATION": Level.URGENT_REFERRAL,
    "FEVER_WITH_STIFF_NECK": Level.URGENT_REFERRAL,
    "FEVER_OVER_7_DAYS": Level.URGENT_REFERRAL,
    "BREATHS_NOT_COUNTED": Level.INCOMPLETE,
    "FAST_BREATHING": Level.SAME_DAY,
    "CHEST_INDRAWING": Level.SAME_DAY,
    "SOME_DEHYDRATION": Level.SAME_DAY,
    "PERSISTENT_DIARRHOEA": Level.SAME_DAY,
    "BLOOD_IN_STOOL": Level.SAME_DAY,
    "FEVER": Level.SAME_DAY,
    "SEVERE_MALNUTRITION": Level.SAME_DAY,
    "MODERATE_MALNUTRITION": Level.FOLLOW_UP,
}


class Assessment(BaseModel):
    model_config = ConfigDict(extra="forbid")

    ageMonths: int
    unableToDrink: bool = False
    vomitsEverything: bool = False
    convulsions: bool = False
    lethargicOrUnconscious: bool = False
    cough: bool = False
    breathsPerMinute: int | None = None
    chestIndrawing: bool = False
    stridorWhenCalm: bool = False
    diarrhoeaDays: int | None = None
    bloodInStool: bool = False
    sunkenEyes: bool = False
    restless: bool = False
    drinksEagerly: bool = False
    drinksPoorly: bool = False
    skinPinch: Literal["NORMAL", "SLOW", "VERY_SLOW"] = "NORMAL"
    feverReported: bool = False
    feverDays: int | None = None
    temperatureC: float | None = None
    stiffNeck: bool = False
    muacMm: int | None = None
    oedemaBothFeet: bool = False


def triage(a: Assessment) -> tuple[Level, set[str]]:
    if not 2 <= a.ageMonths <= 59:
        return Level.AGE_NOT_COVERED, set()

    rules = {
        "UNABLE_TO_DRINK": a.unableToDrink,
        "VOMITS_EVERYTHING": a.vomitsEverything,
        "CONVULSIONS": a.convulsions,
        "LETHARGIC_OR_UNCONSCIOUS": a.lethargicOrUnconscious,
    }
    if a.cough:
        fast = 50 if a.ageMonths < 12 else 40
        rules["BREATHS_NOT_COUNTED"] = a.breathsPerMinute is None
        rules["FAST_BREATHING"] = a.breathsPerMinute is not None and a.breathsPerMinute >= fast
        rules["CHEST_INDRAWING"] = a.chestIndrawing
        rules["STRIDOR_WHEN_CALM"] = a.stridorWhenCalm
    if a.diarrhoeaDays is not None:
        severe = sum([a.lethargicOrUnconscious, a.sunkenEyes, a.unableToDrink or a.drinksPoorly, a.skinPinch == "VERY_SLOW"])
        some = sum([a.restless, a.sunkenEyes, a.drinksEagerly, a.skinPinch != "NORMAL"])
        rules["SEVERE_DEHYDRATION"] = severe >= 2
        rules["SOME_DEHYDRATION"] = severe < 2 and some >= 2
        rules["PERSISTENT_DIARRHOEA"] = a.diarrhoeaDays >= 14
        rules["BLOOD_IN_STOOL"] = a.bloodInStool
    if a.feverReported or (a.temperatureC or 0) >= 37.5:
        rules["FEVER"] = True
        rules["FEVER_WITH_STIFF_NECK"] = a.stiffNeck
        rules["FEVER_OVER_7_DAYS"] = (a.feverDays or 0) > 7
    muac = a.muacMm if a.ageMonths >= 6 else None
    rules["SEVERE_MALNUTRITION"] = a.oedemaBothFeet or (muac is not None and muac < 115)
    rules["MODERATE_MALNUTRITION"] = not rules["SEVERE_MALNUTRITION"] and muac is not None and muac < 125

    found = {name for name, hit in rules.items() if hit}
    return max((FINDINGS[f] for f in found), default=Level.HOME_CARE), found
