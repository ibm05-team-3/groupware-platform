
import { Metric } from '../components/Controls'
import { Grid } from '../components/Grid'
import { number, percent, won } from '../format'

const personColumns = [
  { field: 'empNo', headerName: '사번', width: 105 },
  { field: 'employeeName', headerName: '이름', width: 105 },
  { field: 'departmentName', headerName: '부서', width: 130,
    valueFormatter: ({ value, node }) => value ?? (node?.rowPinned ? '' : '—') },
]
const numeric = (field, headerName, width = 116) => ({
  field, headerName, width, type: 'numericColumn',
  valueFormatter: ({ value, node }) => value == null && node?.rowPinned ? '' : number(value),
})
const totalColumns = [
  numeric('totalPayment', '지급 합계', 130),
  numeric('totalDeduction', '공제 합계', 130),
  numeric('totalNet', '실지급', 140),
]

/** [급여대장 결과] 항목 열과 개인별 최종 금액은 7-1 응답 순서·값을 따르고 합계와 소계를 표시한다. */
export function LedgerTable({ data, label, excel }) {
  const groups = [['PAYMENT', '지급'], ['DEDUCTION', '공제']].flatMap(([kind, headerName]) => {
    const children = data.elements.filter((element) => element.kind === kind).map(({ elementId, name }) => ({
      ...numeric(undefined, name, 128), colId: String(elementId),
      valueGetter: ({ data }) => data?.amounts?.[elementId],
    }))
    return children.length ? [{ headerName, groupId: kind, children }] : []
  })
  const columns = [{ field: 'payMonth', headerName: '귀속월', width: 105 }, ...personColumns, ...groups, ...totalColumns]
  const totals = { ...data.total, payMonth: '합계' }
  return <>
    <div className="mt-4 mb-1.5 flex items-end">
      <h2 className="whitespace-nowrap text-[16px] font-extrabold">급여대장</h2>
      {excel ? <div className="no-print ml-auto">{excel}</div> : null}
    </div>
    <Grid label={label} rows={data.rows} columns={columns} totals={totals}
      getRowId={({ data }) => data.runId == null ? 'total' : data.runId + ':' + data.employeeId} />
    <section>
      <h2 className="mt-4 mb-1.5 text-[16px] font-extrabold">부서별 소계</h2>
      <Grid label="부서별 소계" rows={data.departmentSubtotals} getRowId={undefined}
        columns={[{ field: 'departmentName', headerName: '부서', width: 180 },
          numeric('headcount', '인원', 90), ...totalColumns]} />
    </section>
  </>
}

/** [월별 비교 결과] 7-2 요약의 두 실지급액과 변동을 표시한다. 각 항목의 증감률도 서버 값으로 강조한다. */
export function ComparisonTable({ data, label }) {
  const { baseMonth, compareMonth, summary } = data
  const columns = [
    { field: 'name', headerName: '항목', minWidth: 145, flex: 1 },
    numeric('base', baseMonth, 155), numeric('compare', compareMonth, 155), numeric('diff', '차이', 145),
    { ...numeric('changeRate', '증감률', 120), valueFormatter: ({ value }) => percent(value),
      cellClassRules: { 'text-check': ({ value }) => value != null && Math.abs(value) >= 5 } },
  ]
  return <div className="space-y-3">
    <section aria-label="실지급 합계 비교" className="grid gap-2 sm:grid-cols-2 xl:grid-cols-4">
      <Metric label={baseMonth + ' 실지급'} value={won(summary.base.totalNet)} emphasis />
      <Metric label={compareMonth + ' 실지급'} value={won(summary.compare.totalNet)} />
      <Metric label="차이" value={won(summary.diff)} />
      <Metric label="증감률" value={percent(summary.changeRate)} />
    </section>
    <Grid label={label} rows={data.rows} columns={columns} />
  </div>
}

/** [연간 누계 결과] 7-3 월별 맵에서 해당 연도의 월을 찾고, 없는 달과 서버 합계를 구분해 표시한다. */
export function AnnualTable({ data, query, label }) {
  const months = Array.from({ length: 12 }, (_, index) => {
    const month = index + 1
    const key = String(query.year).padStart(4, '0') + '-' + String(month).padStart(2, '0')
    return {
      ...numeric(undefined, month + '월', 110),
      colId: key,
      valueGetter: ({ data }) => data?.monthlyNet?.[key],
    }
  })
  return <Grid label={label} rows={data.rows} columns={[...personColumns, ...months, ...totalColumns]}
    totals={{ ...data.total, empNo: '합계' }} getRowId={({ data }) => String(data.employeeId ?? 'total')} />
}
