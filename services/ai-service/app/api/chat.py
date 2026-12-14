"""[전송 API] 패널 → POST /ai/chat → 대화/질문/실행 저장 → LangGraph → delta → 답변/성공 저장 → done.

SSE는 구조.md 7장 계약을 따른다. 분류 결과·GP-73 실행 결과에 따라 고정 안내와 마스킹 카드를 보낸다.
"""

import asyncio
import json
import logging
from collections.abc import AsyncIterator
from typing import Any
from uuid import uuid4

import anyio
from fastapi import APIRouter, Depends, Request
from sqlalchemy.exc import SQLAlchemyError
from sse_starlette.sse import EventSourceResponse

from app.api.repository import prepare_session, save_message
from app.api.schemas import ChatRequest
from app.auth import RunContext, require_context
from app.engine.graph import run_graph
from app.engine.intent import OUT_OF_SCOPE_ANSWER
from app.engine.memory_store import Turn
from app.engine.runner import private_value
from app.engine.execution_answer import FAILED_ANSWER, execution_answer
from app.errors import Problem
from app.privacy.vault import VaultError, VaultMasker, load_session, save_session
from app.trace import TraceRecorder

router = APIRouter(prefix="/ai")
logger = logging.getLogger(__name__)


def event(name: str, data: dict[str, Any]) -> dict[str, str]:
    """공개 이벤트 이름·camelCase 데이터 → SSE JSON. ctx/헤더/토큰 맵은 넣지 않는다."""
    return {"event": name, "data": json.dumps(data, ensure_ascii=False)}


@router.post("/chat")
async def chat(body: ChatRequest, request: Request,
               ctx: RunContext = Depends(require_context)) -> EventSourceResponse:
    """채팅 전송
    - URL: POST /ai-service/ai/chat (직접 :8100/ai/chat), 권한: 검증된 context=tenant의 본인 대화
    - 요청: {sessionId?, message, context:{route, selection?}} / 응답: 200 text/event-stream
    - 이벤트: run → step(7개) → delta(여러 개) → card(선택) → done. 스트림 중 실패는 error로 종료
    - 에러: 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED / 403 ACCESS_DENIED
      / 404 SESSION_NOT_FOUND / 503 SERVICE_UNAVAILABLE. 스트림 오류: ENGINE_FAILED 또는 SERVICE_UNAVAILABLE
    - 처리: JWT 주체 → 마스킹 → 대화·질문·run commit → 분류 포함 graph/trace → 답변 commit → done
    - 종료: NEED_INFO는 되묻기, OUT_OF_SCOPE는 REJECTED, 분류·직접 답변 실패나 실행 결과 없음은 FAILED(done)
    """
    db, masker = request.app.state.db, request.app.state.masker
    ctx.run_id = uuid4()
    ctx.masker = masker
    # 1) 이어 쓰는 대화는 세션 대응표를 먼저 읽는다. 깨진 암호면 원문을 모델에 보내지 않는다.
    if isinstance(masker, VaultMasker) and body.session_id is not None:
        try:
            async with db.sessions() as session:
                ctx.pii_tokens = await load_session(session, masker, ctx, body.session_id)
        except VaultError:
            raise Problem(503, "SERVICE_UNAVAILABLE", "개인정보를 가리지 못해 요청을 처리하지 않습니다.") from None
    try:
        routed = masker.mask(body.context.route, ctx)
        ctx.pii_tokens = dict(routed.tokens)
        ctx.entry_route = routed.text[:255]
        masked = masker.mask(body.message, ctx)
        ctx.pii_tokens = dict(masked.tokens)
    except VaultError:
        raise Problem(503, "SERVICE_UNAVAILABLE", "개인정보를 가리지 못해 요청을 처리하지 않습니다.") from None
    ctx.runner = request.app.state.runner
    ctx.confirmations = request.app.state.confirmations
    trace = TraceRecorder(db, masker, ctx)
    ctx.trace = trace
    ctx.registry = request.app.state.registry
    # 2) 소유자 404/저장 실패는 SSE 헤더를 보내기 전에 HTTP ProblemDetail로 응답한다.
    async with db.sessions() as session, session.begin():
        ctx.session_id = await prepare_session(session, ctx, body.session_id, body.message, masker)
        await trace.start(session, body.message)
        question_id = await save_message(session, ctx, "USER", body.message, masker)
        if isinstance(masker, VaultMasker):
            await save_session(session, masker, ctx)

    async def stream() -> AsyncIterator[dict[str, str]]:
        """저장된 실행 → 진행 상황/답변. 연결 종료·예외 시 RUNNING을 FAILED로 정리한다."""
        completed = False
        try:
            yield event("run", {"runId": str(ctx.run_id), "sessionId": str(ctx.session_id)})
            # 3) 이번 질문 이전의 소유 대화 기억만 읽는다. Redis 실패는 서비스가 DB로 대체한다.
            memory = await request.app.state.memory.load(ctx, before_id=question_id)
            # 4) LLM/엔진에는 마스킹한 질문·기억만 전달한다. selection은 아직 소비/저장하지 않는다.
            payload = {"question": masked.text, "context": {"route": ctx.entry_route},
                       "memory": memory.payload(), "_memory_stats": memory.stats()}
            async for progress in run_graph(payload, ctx):
                yield event("step", progress)
            answer, final_status = FAILED_ANSWER, "FAILED"
            cards = []
            intent = payload["intent"]
            if intent["kind"] == "NEED_INFO":
                answer, final_status = intent["clarify_question"], "NEED_INFO"
            elif intent["kind"] == "OUT_OF_SCOPE":
                answer, final_status = OUT_OF_SCOPE_ANSWER, "REJECTED"
            elif 'merged_answer' in payload:
                # Merger가 검증·조립한 마스킹 최종 문장/카드를 기존 표시·저장 경로로 전달한다.
                answer, final_status, cards = payload['merged_answer'], payload['merged_status'], payload['merged_cards']
            elif payload.get("results"):
                answer, final_status, cards = execution_answer(payload["results"], ctx)
            answer, cards = private_value(answer, ctx), private_value(cards, ctx)
            display = private_value(answer, ctx, restore=True)
            for offset in range(0, len(display), 12):
                yield event("delta", {"text": display[offset:offset + 12]})
                await asyncio.sleep(0)
            for card in cards:
                # 5) 모든 카드의 표시용 복사본만 복원한다. confirm의 args/description도 원래 값으로 보여 준다.
                yield event("card", private_value(card, ctx, restore=True))
            # 5) 전부 실패도 안내 메시지를 저장한다. 분류/실행별 종료 상태와 함께 commit 후 정상 done을 보낸다.
            async with db.sessions() as session, session.begin():
                message_id = await save_message(session, ctx, "ASSISTANT", answer, masker, cards=cards)
                await trace.finish(session, final_status)
                if isinstance(masker, VaultMasker):
                    await save_session(session, masker, ctx)
            completed = True
            # 6) DB 커밋 뒤에만 턴을 캐시에 반영한다. 요약/후처리 실패로 저장된 답변을 되돌리지 않는다.
            try:
                committed = await request.app.state.memory.commit_turn(ctx, Turn(
                    role="ASSISTANT", content=masker.mask(answer, ctx).text, message_id=message_id,
                ))
                stats = committed.stats()
                stats["source"] = memory.source
                await trace.update_memory(stats)
            except Exception:
                logger.warning("MEMORY_POST_COMMIT_SKIPPED")
            yield event("done", {"status": final_status, "messageId": message_id})
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            code = "SERVICE_UNAVAILABLE" if isinstance(exc, SQLAlchemyError) else "ENGINE_FAILED"
            yield event("error", {"code": code, "detail": "답변을 처리하지 못했습니다. 다시 시도해 주세요."})
        finally:
            if not completed:
                # 7) SSE 연결 취소도 정리한다. DB 자체 장애라면 복구 후 RUNNING 정리는 후속 운영 작업이다.
                with anyio.CancelScope(shield=True):
                    try:
                        async with db.sessions() as session, session.begin():
                            await trace.finish(session, "FAILED")
                    except SQLAlchemyError:
                        pass

    return EventSourceResponse(stream(), send_timeout=10)
