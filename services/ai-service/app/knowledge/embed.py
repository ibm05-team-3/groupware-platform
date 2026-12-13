"""[임베딩] 글 목록 → gemini-embedding-001 768차원. 768은 저장 전에 길이를 1로 맞춘다.

채팅 모델과 gemini-embedding-2 는 쓰지 않는다. 비밀 값과 벡터 원문은 로그에 남기지 않는다.
"""

from __future__ import annotations

import math

from app.config import get_settings
from app.errors import Problem
from app.llm import log_llm_error

EMBEDDING_MODEL = "gemini-embedding-001"
DIMENSIONS = 768
DOCUMENT_TASK = "RETRIEVAL_DOCUMENT"
QUERY_TASK = "QUESTION_ANSWERING"


def normalize(values: list[float]) -> list[float]:
    """768차원 벡터의 길이를 1로 맞춘다. 영벡터와 다른 차원은 저장하지 않는다."""
    if len(values) != DIMENSIONS:
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")
    norm = math.sqrt(sum(value * value for value in values))
    if norm == 0:
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")
    return [value / norm for value in values]


async def embed_texts(texts: list[str], *, task_type: str) -> list[list[float]]:
    """글마다 하나씩 768차원 벡터를 만든다. 빈 목록은 호출하지 않는다."""
    if not texts:
        return []
    key = get_settings().google_api_key.get_secret_value()
    if not key:
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")
    try:
        from google import genai
        from google.genai import types

        client = genai.Client(api_key=key)
        try:
            result = await client.aio.models.embed_content(
                model=EMBEDDING_MODEL,
                contents=texts,
                config=types.EmbedContentConfig(task_type=task_type, output_dimensionality=DIMENSIONS),
            )
            vectors = [normalize(list(item.values)) for item in result.embeddings]
        finally:
            await client.aio.aclose()
    except Problem:
        raise
    except Exception as exc:
        log_llm_error("embed", exc)
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.") from None
    if len(vectors) != len(texts):
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")
    return vectors
