"""[수동 점검] 개발자의 토큰 파일 → 등록 서버의 tools/list → 이름/입력 키 비교 표.

도구를 실행하거나 자동 등록하지 않는다. 토큰·주소·서버 원문·파일 내용은 출력하지 않는다.
"""

import argparse
import asyncio
from pathlib import Path
from typing import Any
from mcp.types import PaginatedRequestParams

from app.config import Settings
from app.engine.mcp_client import open_session, error_reason
from app.registry import load_registry
from app.registry.input_schema import parse_input_schema


class SafeArgumentParser(argparse.ArgumentParser):
    """잘못된 CLI 인자도 원문을 반사하지 않는다. 토큰을 실수로 인자에 넣어도 재출력하지 않는다."""

    def error(self, message: str) -> None:
        print('MCP_CHECK_ARGUMENTS_INVALID')
        raise SystemExit(2)


async def check(settings: Settings, authorization: str) -> list[dict[str, Any]]:
    """현재 YAML → 서버별 한 세션에서 목록 조회 → 로컬 등록 이름과 상태만 반환한다."""
    registry = load_registry(settings.registry_dirs, service_urls=settings.service_urls)
    groups: dict[str, list] = {}
    for definition in registry.tools.values():
        if definition.kind == 'mcp': groups.setdefault(definition.request['server'], []).append(definition)
    rows = []
    for server, definitions in groups.items():
        tools, failure = {}, None
        try:
            async with asyncio.timeout(settings.mcp_timeout_seconds):
                async with open_session(server, authorization, settings) as session:
                    cursor = None
                    for _ in range(20):
                        page = await session.list_tools(params=PaginatedRequestParams(cursor=cursor))
                        tools.update({tool.name: tool for tool in page.tools})
                        cursor = page.next_cursor
                        if not cursor: break
                    else: raise ValueError('MCP_PROTOCOL_ERROR')
        except Exception as exc:
            failure = error_reason(exc)
        for definition in definitions:
            remote = tools.get(definition.request['tool'])
            local = parse_input_schema(definition.input_schema)
            status = failure or ('NOT_FOUND' if remote is None else 'OK')
            if status == 'OK':
                schema = remote.input_schema
                if set(schema.get('properties', {})) != set(local): status = 'INPUT_KEYS_MISMATCH'
                elif set(schema.get('required', [])) != {k for k, v in local.items() if v.required}: status = 'REQUIRED_KEYS_MISMATCH'
            rows.append({'tool': definition.name, 'server': server, 'status': status})
    return rows


def main() -> None:
    """python -m app.registry.check_mcp --token-file 파일 → 비밀 값 없는 표. 실패면 종료 코드 1."""
    parser = SafeArgumentParser(description='MCP 등록 이름·입력 키 수동 점검')
    parser.add_argument('--token-file', type=Path, required=True)
    args = parser.parse_args()
    try:
        text = args.token_file.read_text(encoding='utf-8').strip()
        if not text or len(text) > 16384 or '\n' in text or '\r' in text:
            raise ValueError('INVALID_TOKEN_FILE')
        authorization = text if text.lower().startswith('bearer ') else 'Bearer ' + text
        rows = asyncio.run(check(Settings(_env_file=None), authorization))
    except Exception:
        print('MCP_CHECK_FAILED')
        raise SystemExit(1) from None
    print('| 등록 도구 | 서버 키 | 결과 |')
    print('|---|---|---|')
    for row in rows: print(f"| {row['tool']} | {row['server']} | {row['status']} |")
    raise SystemExit(0 if all(row['status'] == 'OK' for row in rows) else 1)


if __name__ == '__main__':
    main()
