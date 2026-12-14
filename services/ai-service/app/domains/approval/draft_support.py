"""[기안 지원] 결재 양식 정의 + 모델이 고른 값 → 검증된 입력값·요약. 표준 라이브러리만 쓴다.

모델 출력은 믿지 않는다. 양식에 없는 키는 버리고, 형식·선택지·길이가 틀린 값은 비워 두며,
무엇을 비웠는지 한국어 안내로 돌려준다. 일수·합계는 모델 값을 쓰지 않고 작성 화면과 같은
규칙으로 다시 계산한다. LLM·HTTP·DB를 쓰지 않아 단독으로 검사할 수 있다.
"""

import math
import re
from datetime import date
from typing import Any

SUPPORTED_TYPES = {"TEXT", "TEXTAREA", "NUMBER", "DATE", "SELECT", "ITEM_LIST"}
TEXT_LIMITS = {"TEXT": 200, "TEXTAREA": 2000}
MAX_ROWS = 20
MAX_NUMBER = 10 ** 12
# 작성 화면이 start/end·항목 합계에서 직접 계산하는 값이라, 요청에 없어도 직접 입력하라고 안내하지 않는다.
SCREEN_COMPUTED_KEYS = {"days", "total_amount"}
DATE_PAIRS = (("start_date", "end_date"), ("departure_date", "return_date"))
SUMMARY_TEXT_LIMIT = 120
_ISO = re.compile(r"^\d{4}-\d{2}-\d{2}$")

Fields = list[dict[str, Any]]


def normalize_form(detail: dict[str, Any]) -> dict[str, Any]:
    """양식 상세 응답 → {id, name, fields}. 지원하지 않는 유형은 버리고 sortOrder로 정렬한다.

    응답의 optionsJson을 options로 옮긴다. 필수가 아닌 필드의 정의가 깨져 있어도 전체를 막지 않는다.
    """
    raw_fields = detail.get("fields")
    if not isinstance(raw_fields, list):
        raise ValueError("양식 필드 형식 오류")
    fields = []
    for raw in sorted((f for f in raw_fields if isinstance(f, dict)), key=lambda f: f.get("sortOrder") or 0):
        key, name, kind = raw.get("fieldKey"), raw.get("fieldName"), raw.get("fieldType")
        if not (isinstance(key, str) and isinstance(name, str) and kind in SUPPORTED_TYPES):
            continue
        fields.append({"fieldKey": key, "fieldName": name, "fieldType": kind,
                       "options": raw.get("optionsJson"), "required": bool(raw.get("required"))})
    form_id, form_name = detail.get("id"), detail.get("name")
    if type(form_id) is not int or not isinstance(form_name, str) or not fields:
        raise ValueError("양식 형식 오류")
    return {"id": form_id, "name": form_name, "fields": fields}


def llm_form_view(form: dict[str, Any]) -> dict[str, Any]:
    """모델에 보낼 양식 → 키·이름·유형·필수·선택지/열 정의만. 양식 ID·버전 같은 내부 값은 뺀다."""
    fields = []
    for field in form["fields"]:
        item = {"fieldKey": field["fieldKey"], "fieldName": field["fieldName"],
                "fieldType": field["fieldType"], "required": field["required"]}
        options = field["options"]
        if field["fieldType"] == "SELECT" and isinstance(options, list):
            item["options"] = [o for o in options if isinstance(o, str)]
        elif field["fieldType"] == "ITEM_LIST" and isinstance(options, dict):
            item["columns"] = [{"key": c.get("key"), "label": c.get("label"), "type": c.get("type", "TEXT")}
                               for c in options.get("columns", []) if isinstance(c, dict) and "key" in c]
        fields.append(item)
    return {"name": form["name"], "fields": fields}


def clean_title(value: Any, fallback: str) -> str:
    """제목 후보 → 공백 정리·200자 이내. 비면 양식 이름을 쓴다."""
    text = " ".join(value.split()) if isinstance(value, str) else ""
    return text[:200] or fallback


def _iso_date(value: Any) -> str | None:
    """YYYY-MM-DD이고 실제 달력에 있는 날짜만 통과시킨다."""
    if not isinstance(value, str) or not _ISO.match(value.strip()):
        return None
    try:
        return date.fromisoformat(value.strip()).isoformat()
    except ValueError:
        return None


def _number(value: Any) -> int | float | None:
    """숫자 또는 '1,500' 같은 문자열 → 유한한 숫자. 정수로 떨어지면 int."""
    if isinstance(value, bool):
        return None
    if isinstance(value, str):
        value = value.replace(",", "").strip()
        try:
            value = float(value)
        except ValueError:
            return None
    if not isinstance(value, (int, float)) or not math.isfinite(value) or abs(value) > MAX_NUMBER:
        return None
    return int(value) if float(value).is_integer() else float(value)


def _text(value: Any, limit: int) -> str | None:
    if not isinstance(value, (str, int, float)) or isinstance(value, bool):
        return None
    text = str(value).strip()
    return text[:limit] if text else None


def _item_rows(field: dict[str, Any], value: Any, warnings: list[str]) -> list[dict[str, Any]] | None:
    """ITEM_LIST → 열 정의에 맞춘 행 목록. 열에 없는 키·잘못된 값은 버린다."""
    options = field.get("options")
    columns = options.get("columns") if isinstance(options, dict) else None
    if not isinstance(columns, list) or not isinstance(value, list):
        return None
    kinds = {c["key"]: c.get("type", "TEXT") for c in columns if isinstance(c, dict) and "key" in c}
    rows: list[dict[str, Any]] = []
    for raw in value[:MAX_ROWS]:
        if not isinstance(raw, dict):
            continue
        row: dict[str, Any] = {}
        for key, kind in kinds.items():
            cell = _number(raw.get(key)) if kind == "NUMBER" else _text(raw.get(key), TEXT_LIMITS["TEXT"])
            row[key] = cell if cell is not None else (0 if kind == "NUMBER" else "")
        if any(row.values()):
            rows.append(row)
    if len(value) > MAX_ROWS:
        warnings.append(f"'{field['fieldName']}'은(는) {MAX_ROWS}행까지만 채웠어요.")
    return rows or None


def clean_draft(fields: Fields, raw: dict[str, Any]) -> tuple[dict[str, Any], list[str]]:
    """모델이 고른 값 → (양식 키별 값, 안내 문구). 안내는 양식 순서대로 만든다."""
    values: dict[str, Any] = {}
    warnings: list[str] = []
    for field in fields:
        key, name, kind = field["fieldKey"], field["fieldName"], field["fieldType"]
        value = raw.get(key)
        if value is None or value == "" or value == []:
            cleaned = None
        elif kind == "SELECT":
            options = field.get("options") if isinstance(field.get("options"), list) else []
            cleaned = value.strip() if isinstance(value, str) and value.strip() in options else None
            if cleaned is None:
                warnings.append(f"'{name}'은(는) 선택지에 없는 값이라 비워 두었어요.")
        elif kind == "DATE":
            cleaned = _iso_date(value)
            if cleaned is None:
                warnings.append(f"'{name}'의 날짜를 확인하지 못했어요.")
        elif kind == "NUMBER":
            cleaned = _number(value)
            if cleaned is None:
                warnings.append(f"'{name}'의 숫자를 확인하지 못했어요.")
        elif kind == "ITEM_LIST":
            cleaned = _item_rows(field, value, warnings)
            if cleaned is None:
                warnings.append(f"'{name}'을(를) 채우지 못했어요.")
        else:
            cleaned = _text(value, TEXT_LIMITS.get(kind, TEXT_LIMITS["TEXT"]))
        if cleaned is not None:
            values[key] = cleaned
        elif field.get("required") and key not in SCREEN_COMPUTED_KEYS and value in (None, "", []):
            warnings.append(f"'{name}'은(는) 요청에서 찾지 못했어요. 직접 입력해 주세요.")
    for start_key, end_key in DATE_PAIRS:
        if start_key in values and end_key in values and values[end_key] < values[start_key]:
            del values[end_key]
            warnings.append("종료일이 시작일보다 빨라서 종료일을 비워 두었어요.")
    return values, warnings


def count_weekdays(start_iso: str, end_iso: str) -> int | None:
    """시작일~종료일의 주말을 뺀 평일 수. 작성 화면 countWeekdays와 같은 규칙이며 공휴일은 반영하지 않는다."""
    start, end = _iso_date(start_iso), _iso_date(end_iso)
    if start is None or end is None or end < start:
        return None
    first, last = date.fromisoformat(start).toordinal(), date.fromisoformat(end).toordinal()
    return sum(1 for day in range(first, last + 1) if date.fromordinal(day).weekday() < 5)


def apply_computed(fields: Fields, values: dict[str, Any]) -> dict[str, Any]:
    """양식에 있는 일수·합계 필드를 화면 규칙으로 다시 계산한다. 모델이 준 값은 덮어쓴다."""
    result = dict(values)
    keys = {field["fieldKey"] for field in fields}
    if {"start_date", "end_date", "days"} <= keys:
        result.pop("days", None)
        start, end = result.get("start_date"), result.get("end_date")
        if start and end:
            leave_type = result.get("leave_type")
            if isinstance(leave_type, str) and "반차" in leave_type and start == end:
                result["days"] = 0.5
            else:
                days = count_weekdays(start, end)
                if days is not None:
                    result["days"] = days
    if "total_amount" in keys:
        result.pop("total_amount", None)
        for field in fields:
            options = field.get("options")
            sum_key = options.get("sum_key") if isinstance(options, dict) else None
            if field["fieldType"] == "ITEM_LIST" and sum_key and isinstance(result.get(field["fieldKey"]), list):
                total = sum(row.get(sum_key) or 0 for row in result[field["fieldKey"]]
                            if isinstance(row.get(sum_key) or 0, (int, float)))
                result["total_amount"] = int(total) if float(total).is_integer() else total
                break
    return result


def computed_keys(fields: Fields) -> set[str]:
    """이 양식에서 apply_computed가 실제로 계산하는 키. 사용자가 직접 입력할 칸이 아니다."""
    keys = {field["fieldKey"] for field in fields}
    result = set()
    if {"start_date", "end_date", "days"} <= keys:
        result.add("days")
    if "total_amount" in keys and any(
            field["fieldType"] == "ITEM_LIST" and isinstance(field.get("options"), dict)
            and field["options"].get("sum_key") for field in fields):
        result.add("total_amount")
    return result


def missing_required(fields: Fields, values: dict[str, Any]) -> list[str]:
    """필수인데 비어 있는 필드 이름. 상신 전에 채워야 하므로 사용자에게 알린다.

    일수·합계처럼 화면이 계산하는 칸은 날짜·내역을 채우면 생기므로 직접 입력할 칸으로 세지 않는다.
    """
    computed = computed_keys(fields)
    return [field["fieldName"] for field in fields
            if field.get("required") and field["fieldKey"] not in values and field["fieldKey"] not in computed]


def _display(field: dict[str, Any], value: Any) -> str:
    """요약 표의 칸 → 한 줄 문자열. 긴 글은 줄여 보여 준다."""
    if field["fieldType"] == "ITEM_LIST" and isinstance(value, list):
        text = " / ".join(", ".join(str(v) for v in row.values() if v not in ("", 0)) for row in value)
    else:
        text = str(value)
    text = " ".join(text.split())
    return text if len(text) <= SUMMARY_TEXT_LIMIT else text[:SUMMARY_TEXT_LIMIT - 1] + "…"


def summary_rows(title: str, fields: Fields, values: dict[str, Any]) -> list[dict[str, str]]:
    """채운 내용을 보여 줄 표의 행 → 제목과 채운 필드. 비워 둔 필수 칸은 '(미입력)', 화면 계산 칸은 '(자동 계산)'."""
    computed = computed_keys(fields)
    rows = [{"항목": "제목", "내용": title}]
    for field in fields:
        key = field["fieldKey"]
        if key in values:
            rows.append({"항목": field["fieldName"], "내용": _display(field, values[key])})
        elif key in computed:
            rows.append({"항목": field["fieldName"], "내용": "(자동 계산)"})
        elif field.get("required"):
            rows.append({"항목": field["fieldName"], "내용": "(미입력)"})
    return rows
