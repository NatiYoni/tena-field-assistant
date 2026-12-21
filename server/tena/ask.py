"""Answers a question from the guidance passages, as a stream of events.

The model only rewrites passages that search found. It is never asked to assess a child, and an answer it
does not back with a citation is withdrawn and replaced by the passages themselves.
"""

import logging
import os
from collections.abc import AsyncIterator

import anthropic

from .guidance import SOURCES, mentions_danger, search

log = logging.getLogger("tena.ask")

MODEL = os.environ.get("TENA_MODEL", "claude-opus-5-6")

SYSTEM = """You help community health workers in Ethiopia find what their guidance says.

Answer only from the search results in the user's message, and cite them. If they do not answer the question, say that \
the guidance in this app does not cover it and that the worker should ask their supervisor. Do not add doses, drug \
names, thresholds or steps that are not in the search results, and do not diagnose a particular child.

Write in {language}, in at most four short sentences of plain words, with no headings or lists. Keep numbers and units \
exactly as they are in the results."""

LANGUAGES = {"en": "English", "am": "Amharic"}


def _extracts(passages: list[dict]) -> list[dict]:
    return [
        {"id": p["id"], "title": p["title"], "text": p["text"], "page": p["page"], "source": SOURCES[p["source"]]}
        for p in passages
    ]


async def answer(question: str, language: str, client: anthropic.AsyncAnthropic | None) -> AsyncIterator[tuple[str, dict]]:
    """Yields (event, data). Always ends with exactly one of: not_covered, extracts, done."""
    if mentions_danger(question):
        yield "danger", {}

    passages = search(question)
    if not passages:
        yield "not_covered", {}
        return
    if client is None:
        yield "extracts", {"reason": "ai_off", "passages": _extracts(passages)}
        return

    cited: list[str] = []
    reason = None
    try:
        async with client.beta.messages.stream(
            model=MODEL,
            max_tokens=16000,
            betas=["server-side-fallback-2026-07-01"],
            fallbacks="default",
            output_config={"effort": "low"},
            system=SYSTEM.format(language=LANGUAGES[language]),
            messages=[
                {
                    "role": "user",
                    "content": [
                        {
                            "type": "search_result",
                            "source": p["id"],
                            "title": p["title"],
                            "content": [{"type": "text", "text": p["text"]}],
                            "citations": {"enabled": True},
                        }
                        for p in passages
                    ]
                    + [{"type": "text", "text": question}],
                }
            ],
        ) as stream:
            async for text in stream.text_stream:
                yield "text", {"text": text}
            message = await stream.get_final_message()
        if message.stop_reason != "end_turn":
            reason = "ai_stopped"
        for block in message.content:
            for citation in getattr(block, "citations", None) or []:
                if citation.source not in cited:
                    cited.append(citation.source)
        if reason is None and not cited:
            reason = "no_citation"
    except (anthropic.RateLimitError, anthropic.APIConnectionError) as e:
        log.warning("ask: %s", type(e).__name__)
        reason = "ai_unavailable"
    except anthropic.APIStatusError as e:
        log.error("ask: status %s, request %s", e.status_code, e.request_id)
        reason = "ai_unavailable"

    if reason:
        # The app clears any text it has already shown when it receives this.
        yield "extracts", {"reason": reason, "passages": _extracts(passages)}
    else:
        yield "done", {"passages": _extracts([p for p in passages if p["id"] in cited])}
