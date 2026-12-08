import type { GridApi } from 'ag-grid-community'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { showError } from '../api/client'
import { hrApi } from '../api/hrApi'
import type { CommonCode, CommonCodeGroup, UseYnFilter } from '../api/types'
import { ActionButton, inputClass, PageHeader, RadioGroup, SearchField, SearchPanel, SectionHeader, ToolButton, USE_YN_OPTIONS } from '../components/ui'
import { checkCol, numberCol, rowNoCol, selectCol, stateCol, textCol } from '../grid/columns'
import DataGrid from '../grid/DataGrid'
import { confirmDiscard, useEditableRows, type EditRow, finishEditing } from '../grid/editableRows'
import { GROUPS } from '../hooks/useCommonCodes'
import { condParams, gridRows, printReport } from '../report/report'
import { exportCsv } from '../utils/excel'

/** 발령구분의 참조1 = 확정 시 처리 방식 (백엔드 AppointmentKind) */
const APPOINTMENT_KINDS = [
  { value: 'GENERAL', label: '일반' },
  { value: 'HIRE', label: '채용' },
  { value: 'LEAVE', label: '휴직' },
  { value: 'RETURN', label: '복직' },
  { value: 'RESIGN', label: '퇴직' },
]

/** 공통코드: 왼쪽 그룹, 오른쪽 선택한 그룹의 코드. 코드 값은 저장 후 바꿀 수 없다(데이터가 참조) */
export default function CommonCodePage() {
  const [keyword, setKeyword] = useState('')
  const [useYn, setUseYn] = useState<UseYnFilter>('ALL')
  const [selectedGroup, setSelectedGroup] = useState<EditRow<CommonCodeGroup> | null>(null)
  const [groupApi, setGroupApi] = useState<GridApi | null>(null)
  const [codeApi, setCodeApi] = useState<GridApi | null>(null)
  const groups = useEditableRows<CommonCodeGroup>()
  const codes = useEditableRows<CommonCode>()
  const { load: loadGroups } = groups
  const { load: loadCodes } = codes

  const codesSeq = useRef(0) // 코드 조회 순번: 그룹을 빠르게 바꿔 누르면 늦게 온 앞 그룹 코드는 버린다
  const loadCodesOf = useCallback(
    async (groupCode: string | null, filter: UseYnFilter) => {
      const seq = ++codesSeq.current
      // 먼저 비운다: 새 그룹 코드가 오기 전에 [저장]하면 앞 그룹 코드가 새 그룹으로 저장되므로
      loadCodes([])
      if (!groupCode) return
      try {
        const list = await hrApi.commonCodes([groupCode], filter)
        if (seq === codesSeq.current) loadCodes(list)
      } catch (e) {
        if (seq === codesSeq.current) showError(e)
      }
    },
    [loadCodes],
  )

  const search = useCallback(
    async (filter: UseYnFilter = useYn, text: string = keyword) => {
      try {
        const list = await hrApi.commonCodeGroups('ALL', text)
        loadGroups(list)
        const keep = list.find((g) => g.groupCode === selectedGroup?.groupCode) ?? list[0] ?? null
        setSelectedGroup(keep ? ({ ...keep, _key: `id-${keep.id}` } as EditRow<CommonCodeGroup>) : null)
        await loadCodesOf(keep?.groupCode ?? null, filter)
      } catch (e) {
        showError(e)
      }
    },
    [loadGroups, loadCodesOf, useYn, keyword, selectedGroup],
  )

  useEffect(() => {
    search('ALL', '')
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const hasChanges = groups.hasChanges || codes.hasChanges

  const onSave = async () => {
    await finishEditing(groupApi, codeApi)
    if (!groups.hasChanges && !codes.hasChanges) return window.alert('변경된 내용이 없습니다.') // 막 끝난 셀 편집까지 보려고 다시 읽음
    let groupsSaved = false
    const groupBatch = groups.toBatch()
    try {
      if (groups.hasChanges) {
        await hrApi.saveCommonCodeGroups(groupBatch)
        groupsSaved = true
      }
      // 선택 그룹을 같은 저장에서 지웠으면 그 코드도 함께 지워졌다 → 코드 저장은 보내지 않는다 (보내면 404 로 '성공했는데 오류 창')
      const groupDeleted = !!selectedGroup?.id && groupBatch.deletedIds.includes(selectedGroup.id)
      if (codes.hasChanges && selectedGroup?.id && !groupDeleted) await hrApi.saveCommonCodes(selectedGroup.groupCode, codes.toBatch())
      window.alert('저장되었습니다.')
      await search()
    } catch (e) {
      showError(e)
      // 그룹은 저장됐는데 코드 저장이 실패했으면 그룹 목록만 서버 상태로 (그대로 두면 다시 [저장] 때 '이미 있는 그룹코드').
      // 코드 그리드는 그대로 둔다: 입력한 코드를 고쳐 다시 저장할 수 있게
      if (groupsSaved) {
        try {
          const list = await hrApi.commonCodeGroups('ALL', keyword)
          loadGroups(list)
          // 선택한 그룹을 같은 저장에서 지웠으면 그 코드는 저장할 곳이 없다 → 처음처럼 다시 조회 (계속 404 나지 않게).
          // 지운 검사를 먼저: 같은 그룹코드로 다시 추가했으면 그룹코드로 찾을 때 새 그룹이 걸려 지운 그룹의 코드가 남는다
          if (selectedGroup?.id && groupBatch.deletedIds.includes(selectedGroup.id)) await search()
          else {
            // 기존 그룹은 id 로, 새로 추가한 그룹(id 없음)은 그룹코드로 찾는다.
            // 지운 게 아니라 검색어에 안 걸려 목록에 없을 뿐이면 선택·코드 입력은 그대로 둔다
            const keep = list.find((g) => (selectedGroup?.id ? g.id === selectedGroup.id : g.groupCode === selectedGroup?.groupCode))
            if (keep) setSelectedGroup({ ...keep, _key: `id-${keep.id}` } as EditRow<CommonCodeGroup>)
          }
        } catch (reloadError) {
          showError(reloadError)
        }
      }
    }
  }

  const selectGroup = (group: EditRow<CommonCodeGroup> | undefined) => {
    if (!group || group._key === selectedGroup?._key) return
    if (!confirmDiscard(codes.hasChanges)) return
    setSelectedGroup(group)
    loadCodesOf(group.id ? group.groupCode : null, useYn)
  }

  const removeSelected = (api: GridApi | null, remove: (rows: never[]) => void) => {
    const selected = api?.getSelectedRows() ?? []
    if (selected.length === 0) return window.alert('삭제할 행을 선택하세요.')
    remove(selected as never[])
    api?.deselectAll()
  }

  const groupColumns = useMemo(
    () => [
      rowNoCol(),
      stateCol(),
      textCol('groupCode', '그룹코드', { required: true, width: 170, editable: (r) => r._state === 'C' }),
      textCol('name', '그룹명', { required: true, flex: 1, width: 120 }),
      // 그룹 '사용' 열 없음: 쓸지 말지는 코드마다 사용여부로 정한다 (그룹 사용여부는 어디서도 보지 않음)
      numberCol('sortOrder', '정렬', { width: 64, align: 'center' }),
    ],
    [],
  )

  const isAppointmentType = selectedGroup?.groupCode === GROUPS.APPOINTMENT_TYPE
  const codeColumns = useMemo(
    () => [
      rowNoCol(),
      stateCol(),
      textCol('code', '코드', { required: true, width: 70, align: 'center', editable: (r) => r._state === 'C' }),
      textCol('name', '코드한글명', { required: true, width: 120 }),
      textCol('nameEn', '코드영문명', { width: 110 }),
      textCol('abbrName', '약어명', { width: 90 }),
      textCol('abbrNameEn', '약어영문명', { width: 90 }),
      checkCol('useYn', '사용여부', { width: 70 }),
      numberCol('sortOrder', '정렬순번', { width: 70, align: 'center' }),
      isAppointmentType
        ? selectCol('ref1', '참조1', APPOINTMENT_KINDS, { width: 160 })
        : textCol('ref1', '참조1', { width: 90 }),
      textCol('ref2', '참조2', { width: 90 }),
      textCol('remark', '비고', { flex: 1, width: 130 }),
    ],
    [isAppointmentType],
  )

  return (
    <div>
      <PageHeader title="공통코드" path={['경영정보', '인사관리', '기초자료', '공통코드']}>
        <ActionButton
          icon="print"
          onClick={() => {
            if (!selectedGroup) return window.alert('출력할 공통코드 그룹을 선택하세요.')
            printReport('hr/CommonCode.rpt', '공통코드 목록', { grdR01: gridRows(codeApi) }, condParams([
              `그룹 : ${selectedGroup.name} (${selectedGroup.groupCode})`,
            ]))
          }}
        >
          출력
        </ActionButton>
        <ActionButton icon="save" onClick={onSave}>저장</ActionButton>
        <ActionButton icon="search" onClick={() => confirmDiscard(hasChanges) && search()}>조회</ActionButton>
        <ActionButton
          icon="reset"
          onClick={() => {
            if (!confirmDiscard(hasChanges)) return
            setKeyword('')
            setUseYn('ALL')
            search('ALL', '')
          }}
        >
          초기화
        </ActionButton>
      </PageHeader>

      <SearchPanel>
        <SearchField label="그룹코드/명" grow>
          <input
            className={`${inputClass} w-52`}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            // 한글 조합 중 Enter 는 무시(두 번 조회 방지), 저장 안 한 변경이 있으면 먼저 확인
            onKeyDown={(e) => e.key === 'Enter' && !e.nativeEvent.isComposing && confirmDiscard(hasChanges) && search()}
          />
        </SearchField>
        <SearchField label="코드 사용여부" grow>
          <RadioGroup
            name="codeUseYn"
            value={useYn}
            options={USE_YN_OPTIONS}
            onChange={(v) => {
              if (!confirmDiscard(codes.hasChanges)) return
              setUseYn(v)
              loadCodesOf(selectedGroup?.id ? selectedGroup.groupCode : null, v)
            }}
          />
        </SearchField>
      </SearchPanel>

      <div className="flex gap-4">
        <div className="w-[520px] shrink-0">
          <SectionHeader title="공통코드 그룹" count={groups.rows.length}>
            <ToolButton icon="plus" onClick={() => groups.add({ useYn: true, sortOrder: groups.rows.length * 10 })}>행추가</ToolButton>
            <ToolButton icon="minus" onClick={() => removeSelected(groupApi, groups.removeRows)}>행삭제</ToolButton>
          </SectionHeader>
          <DataGrid<EditRow<CommonCodeGroup>>
            height="calc(100vh - 290px)"
            rowData={groups.rows}
            columnDefs={groupColumns}
            rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: false, enableClickSelection: false }}
            rowClassRules={{
              'row-deleted': (p) => p.data?._state === 'D',
              'row-current': (p) => p.data?._key === selectedGroup?._key,
            }}
            onRowClicked={(e) => selectGroup(e.data)}
            onCellValueChanged={(e) => e.data && groups.markChanged(e.data)}
            onApi={setGroupApi}
          />
        </div>
        <div className="min-w-0 flex-1">
          <SectionHeader title={`공통코드 목록${selectedGroup ? ` - ${selectedGroup.name}` : ''}`} count={codes.rows.length}>
            <ToolButton
              icon="plus"
              disabled={!selectedGroup?.id}
              title={selectedGroup?.id ? undefined : '그룹을 먼저 저장하세요'}
              onClick={() => codes.add({ useYn: true, sortOrder: (codes.rows.length + 1) * 10 })}
            >
              행추가
            </ToolButton>
            <ToolButton icon="minus" onClick={() => removeSelected(codeApi, codes.removeRows)}>행삭제</ToolButton>
            <ToolButton icon="excel" onClick={() => exportCsv(codeApi, `공통코드_${selectedGroup?.groupCode ?? ''}`)}>엑셀</ToolButton>
          </SectionHeader>
          <DataGrid<EditRow<CommonCode>>
            height="calc(100vh - 290px)"
            rowData={codes.rows}
            columnDefs={codeColumns}
            rowSelection={{ mode: 'multiRow', checkboxes: true, headerCheckbox: true, enableClickSelection: false }}
            rowClassRules={{ 'row-deleted': (p) => p.data?._state === 'D' }}
            onCellValueChanged={(e) => e.data && codes.markChanged(e.data)}
            onApi={setCodeApi}
          />
        </div>
      </div>
    </div>
  )
}
