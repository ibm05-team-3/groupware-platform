import type { GridApi } from 'ag-grid-community'

/**
 * 리포트 출력 (화면 데이터 방식) — 출력은 팝업 창(public/report/viewer.html)에서 그린다.
 * 서식(.rpt)은 IMWARE 리포트 도구로 만들어 public/report/<업무>/<서식>.rpt 에 저장한다 (도구 [설정] → 서식 저장 폴더 = frontend/public/report).
 * 데이터는 서버가 다시 조회하지 않고 화면이 받은 값을 넘긴다 → 기존 API 의 권한·tenant 검사를 그대로 탄다.
 * 그리는 일은 리포트 도구 엔진(public/report/engine.js, 도구 설치 폴더 web/engine.js 사본)이 한다.
 *
 * 흐름: [출력] 클릭 → 팝업을 바로 연다(비동기 뒤에 열면 팝업 차단) → 팝업이 opener.a2rReport(id) 로 데이터를 받아 그림.
 */

type Row = Record<string, unknown>
type Datasets = Record<string, Row[]>
interface ReportJob {
  path: string
  title: string
  data: { datasets: Record<string, { rows: Row[] }>; params: Row }
}

declare global {
  interface Window {
    /** 출력 팝업이 부른다: id 의 출력 내용 (데이터를 모으는 중이면 끝날 때까지 기다림) */
    a2rReport?: (id: string) => Promise<ReportJob | undefined>
  }
}

const jobs = new Map<string, Promise<ReportJob>>()
window.a2rReport = (id) => {
  const job = jobs.get(id)
  jobs.delete(id) // 한 번 넘기면 끝 (팝업을 새로 고치면 '출력할 내용이 없습니다')
  return job ?? Promise.resolve(undefined)
}

/** 화면 필드 이름 → 서식 필드 이름 (deptNm → DEPT_NM). 리포트 도구 규칙과 같다 */
const toFieldName = (key: string) => key.replace(/([a-z0-9])([A-Z])/g, '$1_$2').toUpperCase()
const toFormRow = (row: Row): Row => Object.fromEntries(Object.entries(row).map(([k, v]) => [toFieldName(k), v ?? '']))

/**
 * 출력 팝업을 연다. 반드시 클릭 처리 안에서 바로 부른다 (팝업 차단).
 * @param path     public/report 아래 서식 경로 (예: 'hr/EmployeeCard.rpt')
 * @param datasets 서식의 데이터셋 이름 → 화면 행 (camelCase 키는 대문자 밑줄로 바꿔 넘김). 모으는 데 시간이 걸리면 Promise
 */
export function printReport(path: string, title: string, datasets: Datasets | Promise<Datasets>, params: Row = {}) {
  const id = crypto.randomUUID()
  const job = Promise.resolve(datasets).then((sets) => ({
    path: `/report/${path}`,
    title,
    data: { datasets: Object.fromEntries(Object.entries(sets).map(([name, rows]) => [name, { rows: rows.map(toFormRow) }])), params },
  }))
  job.catch(() => undefined) // 실패는 팝업이 받아서 알린다 (여기서 처리 안 된 오류로 남지 않게)
  jobs.set(id, job)
  const popup = window.open(`/report/viewer.html#${id}`, `report-${id}`, 'width=1200,height=900,resizable=yes,scrollbars=yes')
  if (!popup) {
    jobs.delete(id)
    window.alert('출력 팝업이 차단되었습니다. 브라우저 주소창의 팝업 차단을 해제해 주세요.')
  }
}

/** 조회조건 글 목록 → 서식 파라미터 cond1, cond2 … (서식이 조건마다 칸을 나눠 간격을 맞춰 찍는다) */
export const condParams = (conds: string[]): Row => Object.fromEntries(conds.map((c, i) => [`cond${i + 1}`, c]))

/**
 * 그리드에 보이는 행 → 출력 행. 칸은 화면에 보이는 컬럼(순번·상태·체크박스 제외), 값은 화면 글자 그대로
 * (코드 → 이름 포매터 적용, 체크박스 Y/N). 삭제 표시한 행은 뺀다. 키는 컬럼 id(= 필드) → 서식 필드 FIELD_NAME
 */
export function gridRows(api: GridApi | null | undefined): Row[] {
  if (!api) return []
  const cols = api.getAllDisplayedColumns().filter((c) => !c.getColId().startsWith('_') && !c.getColId().startsWith('ag-Grid'))
  const rows: Row[] = []
  api.forEachNodeAfterFilterAndSort((node) => {
    if (!node.data || (node.data as { _state?: string })._state === 'D') return
    rows.push(
      Object.fromEntries(
        cols.map((c) => {
          const raw = api.getCellValue({ rowNode: node, colKey: c })
          // 체크박스는 포매터보다 먼저 (AG Grid 가 boolean 컬럼에 'true'/'false' 포매터를 붙임 — excel.ts 와 같은 이유)
          const shown = typeof raw === 'boolean' ? (raw ? 'Y' : 'N') : api.getCellValue({ rowNode: node, colKey: c, useFormatter: true })
          return [c.getColId(), shown ?? '']
        }),
      ),
    )
  })
  return rows
}
