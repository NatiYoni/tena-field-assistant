import hashlib
import json
import uuid
from concurrent.futures import ThreadPoolExecutor
from types import SimpleNamespace

import anthropic
import httpx
import pytest
from fastapi.testclient import TestClient

from tena.app import Worker, create_app
from tena.store import Store


def digest(code):
    return hashlib.sha256(code.encode()).hexdigest()


WORKERS = {
    digest("almaz-code"): Worker("almaz", "post-1"),
    digest("bekele-code"): Worker("bekele", "post-1"),
    digest("other-code"): Worker("chaltu", "post-2"),
}


class FakeAI:
    """Stands in for the Anthropic client: `text` is streamed, `cites` are the sources it cites."""

    def __init__(self, text="Fast is 50 or more.", cites=("fast-breathing",), stop="end_turn", error=None):
        self.text, self.cites, self.stop, self.error, self.calls = text, cites, stop, error, []
        self.beta = SimpleNamespace(messages=self)

    def stream(self, **request):
        self.calls.append(request)
        return self

    async def __aenter__(self):
        if self.error:
            raise self.error
        return self

    async def __aexit__(self, *_):
        return False

    @property
    async def text_stream(self):
        for word in self.text.split():
            yield word + " "

    async def get_final_message(self):
        citations = [SimpleNamespace(source=s) for s in self.cites]
        return SimpleNamespace(stop_reason=self.stop, content=[SimpleNamespace(type="text", text=self.text, citations=citations)])


@pytest.fixture
def make(tmp_path):
    def build(ai=None):
        return TestClient(create_app(Store(str(tmp_path / "t.db")), WORKERS, ai))

    return build


def auth(code="almaz-code"):
    return {"Authorization": f"Bearer {code}"}


def op(entity="child-1", kind="CHILD", base=0, payload=None, op_id=None):
    return {"opId": op_id or uuid.uuid4().hex, "kind": kind, "entityId": entity, "baseVersion": base, "payload": payload or {"name": "Demo"}}


def push(client, *ops, code="almaz-code"):
    r = client.post("/v1/sync/push", json={"ops": list(ops)}, headers=auth(code))
    assert r.status_code == 200, r.text
    return r.json()["results"]


def pull(client, cursor=0, code="almaz-code", limit=100):
    return client.get("/v1/sync/pull", params={"cursor": cursor, "limit": limit}, headers=auth(code)).json()


def ask(client, question, language="en"):
    r = client.post("/v1/ask", json={"question": question, "language": language}, headers=auth())
    assert r.status_code == 200
    events = []
    for block in r.text.strip().split("\n\n"):
        name, data = block.split("\n")
        events.append((name.removeprefix("event: "), json.loads(data.removeprefix("data: "))))
    return events


def test_needs_a_known_access_code(make):
    client = make()
    assert client.get("/v1/sync/pull").status_code == 401
    assert client.get("/v1/sync/pull", headers=auth("wrong")).status_code == 401


def test_a_resend_gets_the_first_answer_and_writes_once(make):
    client = make()
    change = op()
    assert push(client, change) == push(client, change)
    assert pull(client)["records"][0]["version"] == 1


def test_a_stale_edit_gets_the_server_copy_back(make):
    client = make()
    push(client, op(payload={"name": "First"}))
    push(client, op(base=1, payload={"name": "Bekele's edit"}), code="bekele-code")
    [result] = push(client, op(base=1, payload={"name": "Almaz's edit"}))
    assert result["outcome"] == "CONFLICT"
    assert result["current"]["payload"] == {"name": "Bekele's edit"}
    assert result["current"]["version"] == 2


def test_two_phones_racing_on_one_child_cannot_both_win(make):
    client = make()
    push(client, op())
    with ThreadPoolExecutor(8) as pool:
        outcomes = list(pool.map(lambda i: push(client, op(base=1, payload={"name": str(i)}))[0]["outcome"], range(8)))
    assert outcomes.count("ACCEPTED") == 1
    assert outcomes.count("CONFLICT") == 7


def test_health_posts_cannot_see_each_other(make):
    client = make()
    push(client, op(payload={"name": "Post 1"}))
    assert pull(client, code="other-code")["records"] == []
    push(client, op(payload={"name": "Post 2"}), code="other-code")
    assert pull(client)["records"][0]["payload"] == {"name": "Post 1"}


def test_pull_pages_through_everything_once(make):
    client = make()
    push(client, *[op(f"child-{i}") for i in range(5)])
    seen, cursor = [], 0
    while True:
        page = pull(client, cursor, limit=2)
        seen += [r["entityId"] for r in page["records"]]
        cursor = page["cursor"]
        if not page["more"]:
            break
    assert seen == [f"child-{i}" for i in range(5)]
    assert pull(client, cursor)["records"] == []


def visit(level, **assessment):
    return op(uuid.uuid4().hex, "VISIT", payload={"childId": "child-1", "assessment": {"ageMonths": 24, **assessment}, "level": level})


def test_a_visit_must_match_the_rules(make):
    client = make()
    assert push(client, visit("HOME_CARE"))[0]["reason"] == "unknown_child"
    push(client, op())
    results = push(
        client,
        visit("URGENT_REFERRAL", convulsions=True),
        visit("HOME_CARE", convulsions=True),
        visit("HOME_CARE", notAField=True),
    )
    assert [r.get("reason") for r in results] == [None, "level_does_not_match_answers", "bad_assessment"]


def test_visits_cannot_be_edited(make):
    client = make()
    push(client, op())
    first = visit("HOME_CARE")
    push(client, first)
    assert push(client, {**first, "opId": uuid.uuid4().hex, "baseVersion": 1})[0]["reason"] == "visits_cannot_be_edited"


def test_answer_streams_then_names_its_sources(make):
    ai = FakeAI()
    events = ask(make(ai), "How many breaths per minute is too fast?")
    assert "".join(d["text"] for e, d in events if e == "text").strip() == ai.text
    assert events[-1][0] == "done"
    assert [p["id"] for p in events[-1][1]["passages"]] == ["fast-breathing"]
    assert events[-1][1]["passages"][0]["source"]["url"].startswith("https://")


def test_answer_without_a_citation_is_withdrawn(make):
    events = ask(make(FakeAI(cites=())), "How many breaths per minute is too fast?")
    assert events[-1][0] == "extracts"
    assert events[-1][1]["reason"] == "no_citation"


@pytest.mark.parametrize("stop", ["refusal", "max_tokens"])
def test_a_cut_off_answer_is_withdrawn(make, stop):
    events = ask(make(FakeAI(stop=stop)), "How many breaths per minute is too fast?")
    assert (events[-1][0], events[-1][1]["reason"]) == ("extracts", "ai_stopped")


def test_falls_back_to_passages_when_the_ai_is_down(make):
    down = anthropic.APIConnectionError(request=httpx.Request("POST", "https://api.example"))
    events = ask(make(FakeAI(error=down)), "How many breaths per minute is too fast?")
    assert events == [("extracts", {"reason": "ai_unavailable", "passages": events[-1][1]["passages"]})]
    assert events[-1][1]["passages"][0]["id"] == "fast-breathing"


def test_unrelated_questions_never_reach_the_ai(make):
    ai = FakeAI()
    assert ask(make(ai), "who won the football match yesterday") == [("not_covered", {})]
    assert ai.calls == []


def test_a_danger_sign_in_the_question_warns_before_anything_else(make):
    events = ask(make(FakeAI()), "the baby had convulsions, how do I count breaths")
    assert events[0] == ("danger", {})


def test_the_ai_sees_the_question_and_passages_only(make):
    ai = FakeAI()
    client = make(ai)
    push(client, op(payload={"name": "Private Name"}))
    ask(client, "what is a fever", "am")
    assert "Private Name" not in json.dumps(ai.calls, default=str)
    assert "Write in Amharic" in ai.calls[0]["system"]
