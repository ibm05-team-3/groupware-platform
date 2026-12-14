package com.goodlifecoder.groupware.hr.common.logging;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SqlLogFormatterTest {

    @Test
    @DisplayName("SQL 로그의 Hibernate 별칭을 처음 나온 순서대로 a, b, c 로 바꾼다 (값·컬럼명은 그대로)")
    void renameAliases() {
        String sql = "select d1_0.id, ea1_0.name from departments d1_0 join employee_assignments ea1_0 "
                + "on ea1_0.department_id=d1_0.id where d1_0.tenant_id='x1_0' and d1_0.code='d1_0'";

        assertThat(SqlLogFormatter.renameAliases(sql)).isEqualTo(
                "select a.id, b.name from departments a join employee_assignments b "
                        + "on b.department_id=a.id where a.tenant_id='x1_0' and a.code='d1_0'");
    }
}
