"""[권한 FAQ 파싱] 화면 청크와 같은 제목 나누기. DB와 임베딩은 쓰지 않는다."""

from pathlib import Path
import re

import pytest

from app.knowledge.permission_faq.parse import MISSING_TITLE, TITLE_TOO_LONG, ParseError, parse_markdown, rank_chunks

ROOT = Path(__file__).resolve().parents[3]
FAQ_DIR = ROOT / "docs" / "user-service" / "faq"
CHUNK_JS = ROOT / "frontends" / "platform-web" / "src" / "pages" / "faqChunks.js"


def screen_headings() -> dict[str, list[str]]:
    """화면이 가진 청크 제목. 파일 순서를 유지한다."""
    text = CHUNK_JS.read_text(encoding="utf-8")
    grouped: dict[str, list[str]] = {}
    for file_name, heading in re.findall(r'"fileName": "([^"]+)",\s*"heading": "([^"]*)"', text):
        grouped.setdefault(file_name, []).append(heading)
    return grouped


def test_screen_files_keep_the_same_headings():
    grouped = screen_headings()
    assert sum(len(headings) for headings in grouped.values()) == 62
    for file_name, headings in grouped.items():
        parsed = parse_markdown((FAQ_DIR / file_name).read_text(encoding="utf-8"))
        assert [chunk.heading for chunk in parsed.chunks] == headings
        assert parsed.title == headings[0]


def test_h3_keeps_parent_and_table_stays_in_section():
    parsed = parse_markdown((FAQ_DIR / "결재-운영.md").read_text(encoding="utf-8"))
    forms = next(chunk for chunk in parsed.chunks if chunk.heading == "양식 관리 (`/approvals/forms`)")
    assert "결재-운영이 할 수 있는 일" in forms.text
    assert "결재-운영 (approval_manager)" in forms.text
    roles = parse_markdown((FAQ_DIR / "역할-배정.md").read_text(encoding="utf-8"))
    table = next(chunk for chunk in roles.chunks if chunk.heading == "화면에서 붙이고 빼는 역할")
    assert "tenant_admin" in table.text
    assert "결재-운영이 할 수 있는 일" not in [chunk.heading for chunk in parsed.chunks]


def test_missing_h1_and_long_heading():
    with pytest.raises(ParseError) as missing:
        parse_markdown("본문만 있습니다.\n")
    assert missing.value.note == MISSING_TITLE
    with pytest.raises(ParseError) as long_title:
        parse_markdown("# " + ("가" * 256) + "\n")
    assert long_title.value.note == TITLE_TOO_LONG


def test_rank_prefers_heading_and_limits_three():
    chunks = [
        ("결재-운영.md", "양식 관리", "결재-운영\n결재 양식"),
        ("결재-열람.md", "전체 문서", "결재-열람\n회사 문서를 본다"),
        ("직원.md", "내 인사정보", "본인"),
        ("급여-승인.md", "정산", "급여"),
        ("근태-관리.md", "휴일", "달력"),
    ]
    ranked = rank_chunks("결재 양식", chunks)
    assert [item[0] for item in ranked][:2] == ["결재-운영.md", "결재-열람.md"]
    assert rank_chunks("   ", chunks) == []
