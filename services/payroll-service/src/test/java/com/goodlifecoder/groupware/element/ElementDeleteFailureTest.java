package com.goodlifecoder.groupware.element;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** 삭제 직전 DB 충돌은 원문 SQL 오류 대신 업무 오류로 Controller에 전달한다. */
class ElementDeleteFailureTest {
  @Test
  void foreignKeyViolationBecomesElementInUse() {
    verifyDeleteFailure(true, "ELEMENT_IN_USE");
  }

  @Test
  void zeroDeletedRowsBecomesVersionConflict() {
    verifyDeleteFailure(false, "VERSION_CONFLICT");
  }

  private void verifyDeleteFailure(boolean foreignKeyViolation, String code) {
    var tenant = UUID.randomUUID();
    var repository = mock(ElementRepository.class);
    var jdbc = mock(NamedParameterJdbcTemplate.class);
    var existing = mock(ElementView.class);
    when(existing.version()).thenReturn(0);
    when(existing.system()).thenReturn(false);
    when(repository.lock(tenant, 1L)).thenReturn(existing);
    when(repository.jdbc()).thenReturn(jdbc);
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Boolean.class))).thenReturn(false);
    if (foreignKeyViolation) {
      when(jdbc.update(startsWith("DELETE FROM payroll_elements"), anyMap()))
          .thenThrow(new DataIntegrityViolationException("foreign key"));
    }
    var row =
        new ElementRow(
            "D", 1L, null, null, null, null, null, null, null, null, null, null, null, null, null,
            null, 0);
    var failure =
        assertThrows(
            ElementProblem.class,
            () -> new ElementBatchService(repository).save(tenant, new ElementBatch(List.of(row))));
    assertEquals(409, failure.getStatusCode().value());
    assertEquals(code, failure.getBody().getProperties().get("code"));
    verify(jdbc)
        .update(
            startsWith("DELETE FROM payroll_elements"),
            argThat(
                (java.util.Map<String, ?> p) ->
                    tenant.equals(p.get("tenant"))
                        && Long.valueOf(1L).equals(p.get("id"))
                        && Integer.valueOf(0).equals(p.get("version"))));
  }
}
