"""[입력 계약] 로더/Dispatcher → 평면 입력 스키마 해석·주체 키 차단·실행 인자 검증. 외부 호출 없음."""

import math
import re
from dataclasses import dataclass
from typing import Any


def forbidden_key(key: str) -> bool:
    """등록/모델 키 → 대소문자·밑줄을 지운 주체 키 비교. 주체는 JWT에서만 얻는다."""
    return key.replace("_", "").lower() in {"tenantid", "userid", "permissions", "authorization"}


@dataclass(frozen=True)
class InputField:
    """타입·필수·설명 → 프롬프트와 코드 검증이 공유하는 정의."""

    type: str
    required: bool
    description: str


def parse_input_schema(schema: dict[str, Any]) -> dict[str, InputField]:
    """YAML 평면 사전 → 검증한 필드. 잘못된 키·타입·중첩은 로더가 안전한 파일 오류로 바꾼다."""
    result = {}
    for key, spec in schema.items():
        if forbidden_key(key) or not re.fullmatch(r"[a-z][a-z0-9_]*", key) or not isinstance(spec, str):
            raise ValueError("입력 키·타입 형식을 확인하세요.")
        match = re.fullmatch(r"(string\[\]|integer\[\]|string|integer|number|boolean)(\?)?(?:\s*:\s*(.*))?", spec.strip())
        if match is None:
            raise ValueError("입력 타입을 확인하세요.")
        result[key] = InputField(match[1], not bool(match[2]), match[3] or "")
    return result


def convert_value(value: Any, kind: str) -> Any:
    """모델 값 → 엄격한 타입 변환. 길이·유한성·배열 원소 오류는 해당 키 누락으로 처리한다."""
    if kind.endswith("[]"):
        if not isinstance(value, list) or len(value) > 50:
            raise ValueError("배열 형식 오류")
        return [convert_value(item, kind[:-2]) for item in value]
    if kind == "string":
        if not isinstance(value, str) or not value.strip() or len(value) > 500:
            raise ValueError("문자열 형식 오류")
        return value
    if kind == "boolean":
        if type(value) is bool:
            return value
        if isinstance(value, str) and value.strip().lower() in ("true", "false"):
            return value.strip().lower() == "true"
        raise ValueError("불리언 형식 오류")
    if type(value) is bool:
        raise ValueError("숫자 형식 오류")
    if kind == "integer":
        if type(value) is int:
            return value
        if isinstance(value, str) and re.fullmatch(r"[+-]?\d+", value.strip()):
            return int(value)
        raise ValueError("정수 형식 오류")
    if kind == "number":
        if not isinstance(value, (int, float, str)):
            raise ValueError("숫자 형식 오류")
        number = float(value)
        if not math.isfinite(number):
            raise ValueError("유한 숫자만 허용")
        return number
    raise ValueError("지원하지 않는 타입")


def validate_args(raw: dict[str, Any], reported_missing: list[str],
                  schema: dict[str, InputField]) -> tuple[dict[str, Any], list[str]]:
    """모델 args/missing → 허용 키·변환 인자·실제 누락 키. 선택값도 잘못 제공하면 되묻는다."""
    args, missing = {}, []
    for key, field in schema.items():
        if forbidden_key(key):
            continue
        if key in reported_missing or key not in raw:
            if field.required or key in reported_missing:
                missing.append(key)
            continue
        try:
            args[key] = convert_value(raw[key], field.type)
        except (ValueError, TypeError, OverflowError):
            missing.append(key)
    return args, missing
