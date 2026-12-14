import type { GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { Department, UseYnFilter } from '../api/types'
import { ActionButton, inputClass, PageHeader, RadioGroup, SearchField, SearchPanel, SectionHeader, ToolButton, USE_YN_OPTIONS } from '../components/ui'
import { checkCol, rowNoCol, selectCol, stateCol, textCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { confirmDiscard, useEditableRows, type EditRow, finishEditing } from '../grid/editableRows'
import { GROUPS, useCommonCodes } from '../hooks/useCommonCodes'
import { condParams, gridRows, printReport } from '../report/report'
import { exportCsv } from '../utils/excel'

/**
 * 부서코드: 부서 자체 정보(코드·이름·근무지역·연구행정·위임전결)를 관리한다.
 * 상위 부서·순서·부서장은 조직도 화면에서 정하고 확정한다.
 */
export default function DepartmentCodePage() {
  const codes = useCommonCodes([GROUPS.WORK_LOCATION, GROUPS.RESEARCH_ADMIN])
  const [workLocation, setWorkLocation] = useState('')
  const [researchAdmin, setResearchAdmin] = useState('')
  const [keyword, setKeyword] = useState('')
  const [useYn, setUseYn] = useState<UseYnFilter>('Y')
  const [allDepartments, setAllDepartments] = useState<Department[]>([])
  const [api, setApi] = useState<GridApi | null>(null)
  const grid = useEditableRows<Department>()
  const { load } = grid

  const search = useCallback(
    async (filter = { workLocation, researchAdmin, keyword, useYn }) => {
      try {
        const [rows, all] = await Promise.all([
          hrApi.departments({
            useYn: filter.useYn,
            keyword: filter.keyword,
            workLocationCode: filter.workLocation,
            researchAdminCode: filter.researchAdmin,
          }),
          hrApi.departments({ useYn: 'ALL' }),
        ])
        load(rows)
        setAllDepartments(all)
      } catch (e) {
        showError(e)
      }
    },
    [load, workLocation, researchAdmin, keyword, useYn],
  )

  useEffect(() => {
    search()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const departmentOptions = useMemo(() => allDepartments.map((d) => ({ value: d.id, label: d.name })), [allDepartments])

  const columns = useMemo(
    () => [
      rowNoCol(),
      stateCol(),
      textCol('code', '부서코드', { required: true, width: 100, align: 'center' }),
      textCol('name', '부서', { required: true, width: 180 }),
      textCol('nameEn', '부서 영문명', { width: 170 }),
      textCol('abbrName', '부서 약어명', { width: 170 }),
      checkCol('useYn', '사용여부', { width: 80 }),
      selectCol('workLocationCode', '근무지역', codes.options(GROUPS.WORK_LOCATION), { width: 110 }),
      selectCol('researchAdminCode', '연구행정', codes.options(GROUPS.RESEARCH_ADMIN), { width: 100 }),
      selectCol('delegatedDepartmentId', '위임전결', departmentOptions, { width: 130 }),
      textCol('remark', '비고', { flex: 1, width: 200 }),
    ],
    [codes, departmentOptions],
  )

  const onSave = async () => {
    await finishEditing(api)
    if (!grid.hasChanges) {
      window.alert('변경된 내용이 없습니다.')
      return
    }
    try {
      await hrApi.saveDepartments(grid.toBatch())
      window.alert('저장되었습니다.')
      await search()
    } catch (e) {
      showError(e)
    }
  }

  const onReset = () => {
    if (!confirmDiscard(grid.hasChanges)) return
    const initial = { workLocation: '', researchAdmin: '', keyword: '', useYn: 'Y' as UseYnFilter }
    setWorkLocation('')
    setResearchAdmin('')
    setKeyword('')
    setUseYn('Y')
    search(initial)
  }

  const onRemoveRows = () => {
    const selected = (api?.getSelectedRows() ?? []) as EditRow<Department>[]
    if (selected.length === 0) return window.alert('삭제할 행을 선택하세요.')
    grid.removeRows(selected)
    api?.deselectAll()
  }

  return (
    <div>
      <PageHeader title="부서코드" path={['경영정보', '인사관리', '조직관리', '부서코드']}>
        <ActionButton
          icon="print"
          onClick={() =>
            printReport('hr/DepartmentCode.rpt', '부서코드 목록', { grdR01: gridRows(api) }, condParams([
                `근무지역 : ${codes.name(GROUPS.WORK_LOCATION, workLocation) || '전체'}`,
                `연구행정구분 : ${codes.name(GROUPS.RESEARCH_ADMIN, researchAdmin) || '전체'}`,
                `부서코드/명 : ${keyword.trim() || '전체'}`,
                `사용여부 : ${USE_YN_OPTIONS.find((o) => o.value === useYn)?.label}`,
              ]),
            )
          }
        >
          출력
        </ActionButton>
        <ActionButton icon="save" onClick={onSave}>저장</ActionButton>
        <ActionButton icon="search" onClick={() => confirmDiscard(grid.hasChanges) && search()}>조회</ActionButton>
        <ActionButton icon="reset" onClick={onReset}>초기화</ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label="근무지역">
          <select className={`${inputClass} w-32`} value={workLocation} onChange={(e) => setWorkLocation(e.target.value)}>
            <option value="">:: 전체 ::</option>
            {codes.options(GROUPS.WORK_LOCATION).filter((o) => !o.disabled).map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
        </SearchField>
        <SearchField label="연구행정구분">
          <select className={`${inputClass} w-32`} value={researchAdmin} onChange={(e) => setResearchAdmin(e.target.value)}>
            <option value="">:: 전체 ::</option>
            {codes.options(GROUPS.RESEARCH_ADMIN).filter((o) => !o.disabled).map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
        </SearchField>
        <SearchField label="부서코드/명" grow>
          <input
            className={`${inputClass} w-52`}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && search()}
          />
        </SearchField>
        <SearchField label="사용여부">
          <RadioGroup name="deptUseYn" value={useYn} options={USE_YN_OPTIONS} onChange={setUseYn} />
        </SearchField>
      </SearchPanel>

      <SectionHeader title="부서목록" count={grid.rows.length}>
        <ToolButton icon="plus" onClick={() => grid.add({ useYn: true, workLocationCode: workLocation || null })}>행추가</ToolButton>
        <ToolButton icon="minus" onClick={onRemoveRows}>행삭제</ToolButton>
        <ToolButton icon="excel" onClick={() => exportCsv(api, '부서코드')}>엑셀</ToolButton>
      </SectionHeader>

      <DataGrid<EditRow<Department>>
        height="calc(100vh - 290px)"
        rowData={grid.rows}
        columnDefs={columns}
        rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
        rowClassRules={{ 'row-deleted': (p) => p.data?._state === 'D' }}
        onCellValueChanged={(e) => e.data && grid.markChanged(e.data)}
        onApi={setApi}
      />
    </div>
  )
}
