import json
from pathlib import Path

import pytest

from tena.guidance import mentions_danger, search
from tena.triage import FINDINGS, Assessment, triage

SHARED = Path(__file__).resolve().parents[2] / "shared"
TRIAGE = json.loads((SHARED / "triage-cases.json").read_text("utf-8"))
SEARCH = json.loads((SHARED / "search-cases.json").read_text("utf-8"))


@pytest.mark.parametrize("case", TRIAGE, ids=lambda c: c["name"])
def test_triage(case):
    level, findings = triage(Assessment(**case["assessment"]))
    assert (level.name, sorted(findings)) == (case["level"], case["findings"])


def test_every_finding_has_a_case():
    assert {f for c in TRIAGE for f in c["findings"]} == set(FINDINGS)


@pytest.mark.parametrize("case", SEARCH, ids=lambda c: c["question"])
def test_search(case):
    ids = [p["id"] for p in search(case["question"], limit=2)]
    assert (case["expect"] in ids) if case["expect"] else ids == []


def test_danger_phrases():
    assert mentions_danger("she can’t drink anything")
    assert mentions_danger("ልጁ መጠጣት አይችልም")
    assert not mentions_danger("how do I use the MUAC tape")
