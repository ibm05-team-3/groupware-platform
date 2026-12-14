"""임베딩 정규화. 모델은 호출하지 않는다."""

import math

import pytest

from app.errors import Problem
from app.knowledge.embed import DIMENSIONS, normalize


def test_normalize_makes_unit_vector():
    values = normalize([3.0] + [0.0] * (DIMENSIONS - 1))
    assert len(values) == DIMENSIONS
    assert math.isclose(math.sqrt(sum(value * value for value in values)), 1.0)


def test_normalize_rejects_wrong_size():
    with pytest.raises(Problem) as error:
        normalize([1.0, 0.0])
    assert error.value.code == "EMBEDDING_UNAVAILABLE"
