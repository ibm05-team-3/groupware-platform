"""[사이트맵 도구] ToolRunner → 공통 지식과 호출자 권한 → 메뉴 항목·바로가기·안내 문장.

메뉴와 순위가 모델 응답에 따라 달라지지 않도록 문자열만 비교한다. 검색 중 파일이나 외부 API를 읽지 않는다.
"""

import re
import unicodedata
from typing import Any

from app.auth.context import RunContext

LOCATION_WORD = re.compile(
    r"^(?:어디\w*|어떻게|메뉴\w*|화면\w*|경로\w*|위치\w*|찾아\w*|들어가\w*|알려\w*|있어\w*|있나요|가나요)$"
)
PARTICLE = re.compile(r"(?<=\w{2})(?:에서는|에서|으로|까지|부터|에는|은|는|을|를|이|가|에|로|의|도|만)$")
TASK_STOP_WORDS = {
    "확인", "조회", "관리", "목록", "보기", "등록", "설정", "수정", "삭제", "내역", "사용", "하다",
}
MAX_RESULTS = 3
CLEAR_MARGIN = 3


def words(text: str) -> tuple[str, ...]:
    """질문과 지식 문구 → NFKC·소문자·어절. 위치 표현과 일부 조사를 빼고 업무 단어를 비교한다."""
    tokens = re.findall(r"[^\W_]+", unicodedata.normalize("NFKC", text).casefold())
    return tuple(PARTICLE.sub("", token) for token in tokens if not LOCATION_WORD.fullmatch(token))


def match(entry: dict[str, Any], query: str, terms: set[str]) -> tuple[tuple[int, int], str] | None:
    """메뉴 한 건 → 점수(일치 단계, 구체성)와 등록 근거. 일치가 없으면 후보에서 뺀다."""
    title = "".join(words(entry["title"]))
    if title and title in query:
        return (4 if title == query else 3, len(title)), entry["title"]
    # 1) 띄어쓰기가 달라도 같은 동의어를 찾는다. 더 긴 문구를 근거로 택한다.
    synonyms = [("".join(words(text)), text) for text in entry["synonyms"]]
    matches = [(len(key), text) for key, text in synonyms if key and key in query]
    if matches:
        length, reason = max(matches, key=lambda candidate: candidate[0])
        return (2, length), reason
    # 2) 제목·동의어로 찾지 못한 경우에만 구체적인 업무 단어가 겹치는 할 일을 사용한다.
    overlap, reason = max(
        ((len(terms.intersection(words(task))), task) for task in entry["tasks"]),
        key=lambda candidate: candidate[0],
    )
    return ((1, overlap), reason) if overlap else None


async def search(args: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """ToolRunner → query·JWT 권한 → ToolResult 봉투. 검색 후보 중 공개할 수 있는 항목만 카드에 넣는다."""
    if ctx.registry is None or "sitemap" not in ctx.registry.knowledge:
        return {"status": "FAILED", "reason": "TOOL_NOT_CONFIGURED"}

    # 1) 제목, 동의어, 할 일 순으로 비교한다. 같은 점수는 짧은 경로와 경로명 순으로 정렬한다.
    tokens = words(args["query"])
    query = "".join(tokens)
    terms = {token for token in tokens if len(token) > 1} - TASK_STOP_WORDS
    ranked = []
    for entry in ctx.registry.knowledge["sitemap"].entries:
        if candidate := match(entry, query, terms):
            score, reason = candidate
            ranked.append((score, entry, reason))
    ranked.sort(key=lambda row: (-row[0][0], -row[0][1], len(row[1]["path"]), row[1]["path"]))

    # 2) 1순위가 비공개면 다른 메뉴로 대체할 경우 질문과 다른 곳을 가리킨다. 여부만 전달한다.
    visible = [row for row in ranked if not row[1]["permissions"]
               or any(ctx.has_permission(permission) for permission in row[1]["permissions"])]
    if ranked and (not visible or visible[0] != ranked[0]):
        return {"status": "OK", "output": {"hiddenByPermission": True},
                "answer": "그 메뉴는 권한이 있는 담당자만 볼 수 있어요"}
    if not visible:
        return {"status": "OK", "output": {"items": []},
                "answer": "그런 메뉴를 찾지 못했어요. 다른 말로 물어봐 주세요."}

    # 3) 목록은 최대 3건. 일치 단계가 높거나 같은 단계에서 구체성 차이가 3 이상이면 첫 카드만 보낸다.
    items = [{"title": entry["title"], "path": entry["path"], "breadcrumb": entry["breadcrumb"], "reason": reason}
             for _, entry, reason in visible[:MAX_RESULTS]]
    card_items = items
    if len(items) > 1:
        first, second = visible[0][0], visible[1][0]
        if first[0] > second[0] or first[1] - second[1] >= CLEAR_MARGIN:
            card_items = items[:1]
    cards = [{"type": "shortcut", "title": item["breadcrumb"], "path": item["path"]} for item in card_items]
    answer = f"{cards[0]['title']}에서 할 수 있어요." if len(cards) == 1 else "아래 화면 중 하나예요."
    return {"status": "OK", "output": {"items": items}, "cards": cards, "answer": answer}
