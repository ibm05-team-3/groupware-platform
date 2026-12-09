"""요청 문장 → 양식 선택 → 필드 조회 → 값 추출·검증 → 작성 화면에 채울 값.

이 에이전트는 아무것도 저장하지 않는다. 검증한 값은 표 카드의 `fill`에 담아 돌려주고,
작성 화면이 그 값을 입력칸에 채운다. 저장·결재선 지정·상신은 사용자가 화면에서 직접 한다.
"""

from app.auth.context import RunContext
from app.domains.approval.agents.result import table, tool_failure
from app.domains.approval.draft_support import (
    apply_computed, clean_draft, clean_title, llm_form_view, missing_required, normalize_form, summary_rows,
)
from app.domains.approval.extractor import ExtractionError, extract_draft
from app.registry.schemas import SubResult

MAX_CANDIDATES = 8


def form_choices(rows: list[dict], reason: str) -> SubResult:
    """양식을 정하지 못했을 때 → 사용 중인 양식 이름을 보여 주고 되묻는다."""
    cards = [table(["양식"], [{"양식": row["name"]} for row in rows[:MAX_CANDIDATES]])] if rows else []
    return SubResult(status="NEED_INFO", reason=reason, cards=cards)


def choose_form(forms: list[dict], form_name: str | None, request: str) -> dict | SubResult:
    """이름이 정확히 하나로 좁혀질 때만 통과시킨다. 말하지 않았다면 요청 문장 안의 양식 이름을 찾는다."""
    if not forms:
        return SubResult(status="NEED_INFO", reason="지금 사용할 수 있는 결재 양식이 없어요. 관리자에게 문의해 주세요.")
    needle = (form_name or "").strip().casefold()
    if needle:
        matches = [row for row in forms if needle in row["name"].casefold()
                   or row["name"].casefold() in needle or str(row.get("code") or "").casefold() == needle]
    else:
        matches = [row for row in forms if row["name"].casefold() in request.casefold()]
    if len(matches) == 1:
        return matches[0]
    return form_choices(matches or forms, "어느 결재 양식으로 작성할지 알려 주세요.")


def usable_forms(output: dict) -> list[dict]:
    """양식 목록 응답 → 사용 중이고 형식이 맞는 양식만."""
    rows = output.get("data")
    if not isinstance(rows, list):
        raise ValueError("양식 목록 형식 오류")
    return [row for row in rows if isinstance(row, dict) and row.get("active") is True
            and type(row.get("id")) is int and isinstance(row.get("name"), str)]


async def run(args: dict, ctx: RunContext) -> SubResult:
    """양식 → 필드 → 추출 → 검증·재계산 → 요약 표 + 화면에 채울 값. 저장은 하지 않는다."""
    tools = ctx.tools
    if tools is None:
        return SubResult(status="FAILED", reason="TOOL_ERROR")
    request = args["request"]
    try:
        listed = await tools.call("approval.list_forms", {})
        if listed.status != "OK":
            return tool_failure(listed)
        chosen = choose_form(usable_forms(listed.output), args.get("form_name"), request)
        if isinstance(chosen, SubResult):
            return chosen

        detail = await tools.call("approval.get_form", {"form_id": chosen["id"]})
        if detail.status != "OK":
            return tool_failure(detail)
        form = normalize_form(detail.output)

        # 1) 모델은 값을 고르기만 한다. 양식 밖 키·선택지 밖 값·틀린 날짜는 코드가 걸러 낸다.
        try:
            title_candidate, raw = await extract_draft(request, llm_form_view(form))
        except ExtractionError as exc:
            return SubResult(status="FAILED", reason=exc.code)
        values, warnings = clean_draft(form["fields"], raw)
        if not values:
            return SubResult(status="NEED_INFO", output={"formName": form["name"], "warnings": warnings},
                             reason="요청에서 채울 내용을 찾지 못했어요. 날짜나 사유처럼 적을 내용을 알려 주세요.")
        # 2) 일수·합계는 모델 값을 쓰지 않고 작성 화면과 같은 규칙으로 다시 계산한다.
        values = apply_computed(form["fields"], values)
        title = clean_title(title_candidate, form["name"])

        # 3) 검증된 값을 표 카드의 fill에 담는다. 작성 화면이 입력칸에 채우고, 채팅 패널에서는 요약 표로만 보인다.
        missing = missing_required(form["fields"], values)
        card = table(["항목", "내용"], summary_rows(title, form["fields"], values))
        card["fill"] = {"formId": form["id"], "title": title, "formData": values, "warnings": warnings}
        output = {"formName": form["name"], "title": title, "needsInput": missing, "warnings": warnings}
        return SubResult(status="OK", output=output, cards=[card])
    except (KeyError, TypeError, ValueError):
        return SubResult(status="FAILED", reason="INVALID_RESPONSE")
