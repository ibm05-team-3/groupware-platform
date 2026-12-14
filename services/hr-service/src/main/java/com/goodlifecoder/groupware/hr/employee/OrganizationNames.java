package com.goodlifecoder.groupware.hr.employee;

import java.util.Map;

/**
 * 직원 응답에 넣을 부서·직위·직급·직무 이름표 (ID → 이름).
 *
 * 직원 목록 20명마다 부서명을 따로 조회하면 쿼리가 수십 번 나가므로,
 * 테넌트의 기준정보를 종류별로 한 번씩만 읽어 메모리에서 이름을 찾는다.
 * 기준정보는 회사당 수십~수백 건이라 부담이 작다. 사용 중지된 항목도 포함한다(과거 소속 표시용).
 */
public record OrganizationNames(
        Map<Long, String> departments,
        Map<Long, String> positions,
        Map<Long, String> grades,
        Map<Long, String> jobs
) {
    public String department(Long id) {
        return id == null ? null : departments.get(id);
    }

    public String position(Long id) {
        return id == null ? null : positions.get(id);
    }

    public String grade(Long id) {
        return id == null ? null : grades.get(id);
    }

    public String job(Long id) {
        return id == null ? null : jobs.get(id);
    }

    /** 이력에 남길 소속 표시. 예) "개발팀 / 팀장", 직위가 없으면 "개발팀" */
    public String assignmentLabel(Long departmentId, Long positionId) {
        String positionName = position(positionId);
        return positionName == null ? department(departmentId) : department(departmentId) + " / " + positionName;
    }
}
