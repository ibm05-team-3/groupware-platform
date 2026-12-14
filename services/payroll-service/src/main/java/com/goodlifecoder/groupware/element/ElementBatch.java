package com.goodlifecoder.groupware.element;

import java.util.List;

/** 변경 행만 전달한다. C/U는 전체 편집 필드, D는 id/version만 사용한다. */
public record ElementBatch(List<ElementRow> rows) {}
