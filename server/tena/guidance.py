"""Passage search over shared/guidance.json. Same method as core/.../Guidance.kt, same test cases."""

import json
import math
import re
from collections import Counter
from pathlib import Path

DATA = json.loads((Path(__file__).resolve().parents[2] / "shared" / "guidance.json").read_text("utf-8"))
PASSAGES: list[dict] = DATA["passages"]
SOURCES: dict[str, dict] = DATA["sources"]
MIN_SCORE = 1.5

_WORD = re.compile(r"[^\W_]+")
_STOP = set(
    "a an and are as at be but by can do does for from give go had has have he her his how i if in is it its "
    "me my no not of on or she should so than that the their them then there this to too was we what when which who will with you your "
    "child baby many much tell say".split()
)


def _stem(w: str) -> str:
    w = w.replace("diarrhoea", "diarrhea").replace("oedema", "edema")
    if len(w) > 5 and w.endswith("ing"):
        return w[:-3]
    if len(w) > 4 and w.endswith(("ed", "es")):
        return w[:-2]
    if len(w) > 3 and w.endswith("s") and not w.endswith("ss"):
        return w[:-1]
    return w


def tokens(text: str) -> list[str]:
    out: list[str] = []
    for w in _WORD.findall(text.lower()):
        if "\u1200" <= w[0] <= "\u137f":
            out.append(w)
            if len(w) > 3:
                out += [w[i : i + 3] for i in range(len(w) - 2)]
        elif w not in _STOP:
            out.append(_stem(w))
    return out


_DOCS = [
    Counter(tokens(f"{p['title']} {p['title']} {p['text']} {p['keywords_en']} {p['keywords_am']}")) for p in PASSAGES
]
_LENGTHS = [sum(d.values()) for d in _DOCS]
_AVERAGE = sum(_LENGTHS) / len(_LENGTHS)
_DF = Counter(t for d in _DOCS for t in d)


def search(question: str, limit: int = 4) -> list[dict]:
    scored = []
    for passage, doc, length in zip(PASSAGES, _DOCS, _LENGTHS):
        score = 0.0
        for t in set(tokens(question)):
            if tf := doc.get(t):
                idf = math.log(1 + (len(PASSAGES) - _DF[t] + 0.5) / (_DF[t] + 0.5))
                score += idf * tf * 2.2 / (tf + 1.2 * (0.25 + 0.75 * length / _AVERAGE))
        if score >= MIN_SCORE:
            scored.append((score, passage))
    scored.sort(key=lambda s: -s[0])
    return [p for _, p in scored[:limit]]


def mentions_danger(question: str) -> bool:
    q = question.lower().replace("’", "'")
    return any(phrase in q for phrases in DATA["danger_phrases"].values() for phrase in phrases)
