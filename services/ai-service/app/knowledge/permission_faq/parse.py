"""[파싱] 권한 FAQ 마크다운 → 제목 청크. H3가 있으면 H3, 없으면 H2, 표는 나누지 않는다."""

from __future__ import annotations

from dataclasses import dataclass
import re

HEADING = re.compile(r"^(#{1,3}) (.+)$")
TOKEN = re.compile(r"[가-힣A-Za-z0-9]{2,}")
PARTICLE = re.compile(r"(할|수|는|은|이|가|을|를|의|에|와|과|도|만|로|으로|야|요)$")
STOP_WORDS = frozenset({
    "있는", "하는", "할수", "어떻게", "해야", "싶은데", "있어", "누구", "누가", "뭐야", "무슨",
    "지금", "사람", "그게", "어디",
})
MAX_HEADING = 255
MISSING_TITLE = "# 제목이 없습니다."
TITLE_TOO_LONG = "제목이 255자를 넘습니다."


class ParseError(Exception):
    """파싱 실패 사유. 문서 상태 설명에 그대로 저장한다."""

    def __init__(self, note: str) -> None:
        super().__init__(note)
        self.note = note


@dataclass(frozen=True)
class FaqChunk:
    """한 제목의 검색 텍스트. text 앞에는 역할 이름과 상위 제목을 붙인다."""

    heading: str
    text: str


@dataclass(frozen=True)
class ParsedDocument:
    """# 제목과 그 아래 청크. title 은 문서 목록에 저장한다."""

    title: str
    chunks: list[FaqChunk]


@dataclass(frozen=True)
class _Block:
    level: int
    title: str
    body: list[str]


def parse_markdown(markdown: str) -> ParsedDocument:
    """마크다운 → 청크. # 이 없거나 제목이 255자를 넘으면 ParseError."""
    blocks: list[_Block] = []
    current: _Block | None = None
    for line in markdown.replace("\r\n", "\n").split("\n"):
        heading = HEADING.match(line)
        if heading:
            if current is not None:
                blocks.append(current)
            current = _Block(len(heading.group(1)), heading.group(2).strip(), [])
        elif current is not None:
            current.body.append(line)
    if current is not None:
        blocks.append(current)
    role = next((block for block in blocks if block.level == 1), None)
    if role is None:
        raise ParseError(MISSING_TITLE)
    if any(len(block.title) > MAX_HEADING for block in blocks):
        raise ParseError(TITLE_TOO_LONG)
    chunks: list[FaqChunk] = []
    for index, block in enumerate(blocks):
        next_block = blocks[index + 1] if index + 1 < len(blocks) else None
        has_child = next_block is not None and next_block.level > block.level
        if block.level == 1 or block.level == 3 or (block.level == 2 and not has_child):
            parent = next(
                (item for item in reversed(blocks[:index]) if item.level < block.level and item.level == 2),
                None,
            )
            body = "\n".join(block.body).strip()
            text = "\n".join(part for part in (role.title, parent.title if parent else "", body) if part)
            chunks.append(FaqChunk(block.title, text))
    return ParsedDocument(role.title, chunks)


def terms_of(question: str) -> list[str]:
    """질문 → 겹침 비교에 쓸 단어. 조사와 너무 흔한 말은 뺀다."""
    terms: list[str] = []
    for match in TOKEN.finditer(question):
        term = PARTICLE.sub("", match.group(0))
        if len(term) >= 2 and term not in STOP_WORDS:
            terms.append(term)
    return list(dict.fromkeys(terms))


def rank_chunks(question: str, chunks: list[tuple[str, str, str]]) -> list[tuple[str, str, str]]:
    """(파일, 제목, 본문) → 질문과 더 많이 겹치는 최대 3개. 검색 가능 파일만 넘긴다."""
    terms = terms_of(question)
    if not terms:
        return []
    scored: list[tuple[int, tuple[str, str, str]]] = []
    for chunk in chunks:
        _file_name, heading, text = chunk
        haystack = f"{heading}\n{text}"
        score = sum((2 if term in heading else 1) for term in terms if term in haystack)
        if score > 0:
            scored.append((score, chunk))
    scored.sort(key=lambda item: item[0], reverse=True)
    return [chunk for _score, chunk in scored[:3]]
