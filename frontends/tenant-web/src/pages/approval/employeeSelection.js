/**
 * 직원 선택 모달의 '전체 선택' 계산.
 * 화면 상태와 떼어 놓아 토글 규칙을 단독으로 검증할 수 있게 했다.
 *
 * @author 문경완
 */

/**
 * 후보 직원 전체의 체크를 켜고 끈다. (참조자 '현재 부서 전체 선택' 버튼용)
 * 이미 결재선에 있는 직원(usedIds)은 대상에서 뺀다.
 * 대상이 모두 체크돼 있으면 전부 해제하고, 하나라도 빠져 있으면 전부 체크한다.
 *
 * @param {Array<{id:number}>} candidates 후보 직원 (예: 한 부서 전체)
 * @param {Map<number, object>} selected 지금까지 체크한 직원 (id → 직원). 바꾸지 않고 새 Map 을 돌려준다.
 * @param {Set<number>} usedIds 이미 결재선에 들어 있는 직원 id
 * @returns {Map<number, object>} 토글한 뒤의 선택 목록
 */
export function toggleCandidates(candidates, selected, usedIds) {
    const targets = candidates.filter((employee) => !usedIds.has(employee.id))
    const next = new Map(selected)
    const allSelected = targets.length > 0 && targets.every((employee) => next.has(employee.id))

    for (const employee of targets) {
        if (allSelected) next.delete(employee.id)
        else next.set(employee.id, employee)
    }
    return next
}
