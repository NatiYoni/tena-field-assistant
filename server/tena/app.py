import hashlib
import hmac
import json
import os
from collections.abc import AsyncIterator
from dataclasses import dataclass
from typing import Annotated, Any, Literal

import anthropic
from fastapi import Depends, FastAPI, HTTPException, Query
from fastapi.responses import StreamingResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, ConfigDict, Field

from .ask import answer
from .store import Store

MAX_PAYLOAD = 16_000


@dataclass(frozen=True)
class Worker:
    worker_id: str
    post_id: str


class Op(BaseModel):
    model_config = ConfigDict(extra="forbid")
    opId: str = Field(min_length=8, max_length=64)
    kind: Literal["CHILD", "VISIT"]
    entityId: str = Field(min_length=1, max_length=64)
    baseVersion: int = Field(ge=0)
    payload: dict[str, Any]


class PushRequest(BaseModel):
    ops: list[Op] = Field(max_length=100)


class Question(BaseModel):
    model_config = ConfigDict(extra="forbid")
    question: str = Field(min_length=2, max_length=500)
    language: Literal["en", "am"] = "en"


def create_app(store: Store, workers: dict[str, Worker], ai: anthropic.AsyncAnthropic | None) -> FastAPI:
    """`workers` maps the SHA-256 of an access code to its owner, so the codes themselves are never stored."""
    app = FastAPI(title="Tena field assistant (demo)")
    bearer = HTTPBearer(auto_error=False)

    def worker(credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)]) -> Worker:
        if credentials:
            digest = hashlib.sha256(credentials.credentials.encode()).hexdigest()
            for known, owner in workers.items():
                if hmac.compare_digest(known, digest):
                    return owner
        raise HTTPException(401, "Unknown access code")

    Signed = Annotated[Worker, Depends(worker)]

    @app.get("/healthz")
    def healthz() -> dict:
        return {"ok": True}

    @app.post("/v1/sync/push")
    def push(request: PushRequest, me: Signed) -> dict:
        results = []
        for op in request.ops:
            if len(json.dumps(op.payload)) > MAX_PAYLOAD:
                results.append({"opId": op.opId, "outcome": "REJECTED", "reason": "too_large"})
            else:
                results.append(store.push(me.post_id, me.worker_id, op.model_dump()))
        return {"results": results}

    @app.get("/v1/sync/pull")
    def pull(me: Signed, cursor: Annotated[int, Query(ge=0)] = 0, limit: Annotated[int, Query(ge=1, le=200)] = 100) -> dict:
        return store.pull(me.post_id, cursor, limit)

    @app.post("/v1/ask")
    async def ask(q: Question, me: Signed) -> StreamingResponse:
        async def events() -> AsyncIterator[str]:
            async for event, data in answer(q.question, q.language, ai):
                yield f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n"

        return StreamingResponse(events(), media_type="text/event-stream", headers={"Cache-Control": "no-store"})

    return app


def from_env() -> FastAPI:
    """TENA_WORKERS is JSON: {"<sha256 of access code>": {"worker_id": "...", "post_id": "..."}}"""
    workers = {digest: Worker(**owner) for digest, owner in json.loads(os.environ["TENA_WORKERS"]).items()}
    ai = anthropic.AsyncAnthropic(timeout=60) if os.environ.get("TENA_AI") == "on" else None
    return create_app(Store(os.environ.get("TENA_DB", "tena.db")), workers, ai)
