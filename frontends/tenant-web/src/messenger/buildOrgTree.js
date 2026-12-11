/**
 * 부서 평면 목록(parentDepartmentId)을 조직도 트리로 바꾼다.
 * 형제는 sortOrder, 같으면 이름 순이다. 상위 부서가 목록에 없거나 순환이 있어도 모든 부서가 한 번씩 나온다.
 *
 * @param {Array<{id:number, parentDepartmentId:number|null, name:string, sortOrder?:number}>} departments
 * @returns {Array<{id:number, name:string, sortOrder:number, children:Array}>} 최상위 부서들
 */
export function buildOrgTree(departments) {
  if (!Array.isArray(departments)) return []

  const compare = (a, b) => a.sortOrder - b.sortOrder || String(a.name).localeCompare(String(b.name), 'ko')
  const nodes = new Map()
  for (const department of departments) {
    nodes.set(department.id, {
      id: department.id,
      name: department.name,
      sortOrder: department.sortOrder ?? 0,
      parentId: department.parentDepartmentId ?? null,
      children: [],
    })
  }

  const roots = []
  for (const node of nodes.values()) {
    const parent = node.parentId !== null && node.parentId !== node.id ? nodes.get(node.parentId) : undefined
    if (parent) parent.children.push(node)
    else roots.push(node)
  }

  // 순환하는 부서는 위에서 닿지 않는다. 하나를 최상위로 꺼내 끊어서 빠짐없이 보이게 한다.
  const reached = new Set()
  const visit = (node) => {
    reached.add(node.id)
    node.children.sort(compare).forEach(visit)
  }
  roots.sort(compare).forEach(visit)
  for (const node of [...nodes.values()].sort(compare)) {
    if (reached.has(node.id)) continue
    const parent = nodes.get(node.parentId)
    if (parent) parent.children = parent.children.filter((child) => child !== node)
    roots.push(node)
    visit(node)
  }

  return roots
}
