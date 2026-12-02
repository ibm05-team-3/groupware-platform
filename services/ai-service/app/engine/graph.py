"""[GP-63 LangGraph] chat → CLASSIFY→PLAN→DISPATCH→EXECUTE→MEMORY→MERGE→MONITOR → SSE step.

구조.md 계약의 RunContext를 모든 단계에 전달한다. 등록된 도메인 handler는 아직 선택/호출하지 않는다.
"""

from collections.abc import AsyncIterator, Awaitable, Callable
from types import ModuleType
from typing import Any, TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from app.auth.context import RunContext
from app.engine import classifier, dispatcher, executor, memory, merger, monitor, planner

STAGES = (
    ("CLASSIFY", classifier), ("PLAN", planner), ("DISPATCH", dispatcher),
    ("EXECUTE", executor), ("MEMORY", memory), ("MERGE", merger), ("MONITOR", monitor),
)


class GraphState(TypedDict):
    """LangGraph 노드 간 데이터. 비밀 헤더·토큰 맵은 state에 넣지 않고 ctx는 클로저로 전달한다."""

    payload: dict[str, Any]


def build_graph(ctx: RunContext) -> CompiledStateGraph:
    """요청 전용 ctx → 통과 노드 연결. 단계 실패는 안전한 reason으로 trace에 남긴 뒤 전파한다."""
    graph = StateGraph(GraphState)

    def node(stage: str, module: ModuleType) -> Callable[[GraphState], Awaitable[GraphState]]:
        """노드 생성 시 stage/module을 고정해 순서와 실패 위치가 잘못 연결되지 않도록 한다."""
        async def invoke(state: GraphState) -> GraphState:
            """LangGraph → 단계 run → 새 payload. 예외 원문을 실패 기록에 남기지 않는다."""
            try:
                return {"payload": await module.run(state["payload"], ctx)}
            except Exception:
                if ctx.trace is not None:
                    await ctx.trace.step(stage, "baseline", {}, {}, "FAILED", "ENGINE_STAGE_FAILED")
                raise
        return invoke

    previous = START
    for stage, module in STAGES:
        graph.add_node(stage, node(stage, module))
        graph.add_edge(previous, stage)
        previous = stage
    graph.add_edge(previous, END)
    return graph.compile()


async def run_graph(payload: dict[str, Any], ctx: RunContext) -> AsyncIterator[dict[str, str]]:
    """chat → 마스킹 입력으로 그래프 실행 → 호출자 payload 갱신·공개 step 반환. 이벤트 계약은 유지한다."""
    async for update in build_graph(ctx).astream({"payload": payload}, stream_mode="updates"):
        for stage, state in update.items():
            # 1) 마지막 payload를 호출자에게 돌려줘 채팅이 검증된 intent로 답변/종료 상태를 정한다.
            payload.update(state["payload"])
            yield {"stage": stage, "status": "OK", "target": "baseline"}
