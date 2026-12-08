
/** 최신 체계에 없는 제외 항목은 저장할 의미가 없으며 다시 개인 추가 후보가 될 수 있다. */
export function reconcileAssignmentItems(items, scheme) {
  const active = new Set(scheme.items.map(({ elementId }) => elementId))
  return items.filter(({ action, elementId }) => action !== 'EXCLUDE' || active.has(elementId))
}

/** 회사 항목 중 현재 체계와 개인 설정에 아직 포함되지 않은 항목만 제시한다. */
export function availableAssignmentItems(catalog, scheme, items) {
  const used = new Set([...scheme.items, ...items].map(({ elementId }) => elementId))
  return catalog.filter(({ id, system, use, kind }) => use && !system && !used.has(id)
    && (kind === 'PAYMENT' || kind === 'DEDUCTION'))
}
