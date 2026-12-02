/**
 * 전자결재 전용 커스텀 날짜 선택 달력 컴포넌트.
 *
 * 특징:
 * - 해당 월에 실제로 필요한 주 수(4주·5주·6주)만 정확히 계산해 불필요한 빈 주를 출력하지 않는다.
 * - 요일 색상 구분(일요일 빨강, 토요일 파랑), 오늘 날짜 강조, 연/월 빠른 선택을 지원한다.
 * - rangeStart / rangeEnd가 전달되면 시작일~종료일 구간을 연한 파란색으로 연결 하이라이트한다.
 * - minDate / maxDate로 선택 불가 날짜(예: 시작일 이전의 종료일)를 비활성화한다.
 *
 * @author 문경완
 */

import { useEffect, useMemo, useRef, useState } from 'react'

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토']

/** "YYYY-MM-DD" 문자열을 로컬 기준 Date(00:00:00)로 파싱한다. 유효하지 않으면 null. */
function parseIsoDate(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return null
  }
  const [y, m, d] = value.split('-').map(Number)
  const date = new Date(y, m - 1, d)
  if (date.getFullYear() !== y || date.getMonth() !== m - 1 || date.getDate() !== d) {
    return null
  }
  return date
}

/** Date 객체를 "YYYY-MM-DD" 문자열로 변환한다. */
function toIsoDate(date) {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/** 화면 표시용: "2026-12-03 (목)" 형식 */
function formatDisplayDate(isoString) {
  const date = parseIsoDate(isoString)
  if (!date) return ''
  return `${isoString} (${WEEKDAYS[date.getDay()]})`
}

/**
 * 해당 연·월에 실제로 필요한 주 수(4주=28칸, 5주=35칸, 6주=42칸)만큼만 달력 셀을 생성한다.
 */
function buildCalendarCells(year, month) {
  const firstDayOfMonth = new Date(year, month, 1)
  const startWeekday = firstDayOfMonth.getDay()
  const daysInMonth = new Date(year, month + 1, 0).getDate()
  const daysInPrevMonth = new Date(year, month, 0).getDate()

  // 불필요한 빈 주를 출력하지 않도록 해당 월을 채우는 최소 주 수만 계산한다.
  const totalWeeks = Math.ceil((startWeekday + daysInMonth) / 7)
  const totalCells = totalWeeks * 7

  const cells = []

  // 앞쪽 이전 달 날짜 채우기
  for (let i = startWeekday - 1; i >= 0; i--) {
    const date = new Date(year, month - 1, daysInPrevMonth - i)
    cells.push({ date, iso: toIsoDate(date), inCurrentMonth: false })
  }

  // 이번 달 날짜 채우기
  for (let day = 1; day <= daysInMonth; day++) {
    const date = new Date(year, month, day)
    cells.push({ date, iso: toIsoDate(date), inCurrentMonth: true })
  }

  // 마지막 주의 남은 요일 칸만 다음 달 날짜로 채우기
  let nextDay = 1
  while (cells.length < totalCells) {
    const date = new Date(year, month + 1, nextDay++)
    cells.push({ date, iso: toIsoDate(date), inCurrentMonth: false })
  }

  return cells
}

/**
 * @param {object} props
 * @param {string} props.value         선택된 날짜 ("YYYY-MM-DD" 또는 "")
 * @param {function} props.onChange    날짜 변경 콜백 (nextIsoString) => void
 * @param {string} [props.placeholder] 미선택 시 안내 문구
 * @param {string} [props.minDate]     선택 가능한 최소 날짜 ("YYYY-MM-DD")
 * @param {string} [props.maxDate]     선택 가능한 최대 날짜 ("YYYY-MM-DD")
 * @param {string} [props.rangeStart]  기간 하이라이트 시작일 ("YYYY-MM-DD")
 * @param {string} [props.rangeEnd]    기간 하이라이트 종료일 ("YYYY-MM-DD")
 */
function DatePickerInput({
                           value = '',
                           onChange,
                           placeholder = '날짜를 선택하세요',
                           minDate = '',
                           maxDate = '',
                           rangeStart = '',
                           rangeEnd = '',
                         }) {
  const rootRef = useRef(null)
  const [open, setOpen] = useState(false)

  const todayIso = useMemo(() => toIsoDate(new Date()), [])

  const [viewYear, setViewYear] = useState(() => {
    const base = parseIsoDate(value) || parseIsoDate(rangeStart) || new Date()
    return base.getFullYear()
  })
  const [viewMonth, setViewMonth] = useState(() => {
    const base = parseIsoDate(value) || parseIsoDate(rangeStart) || new Date()
    return base.getMonth()
  })

  /** 달력을 열 때마다 현재 선택값(또는 기간 시작일, 오늘)의 연·월로 맞춘다. */
  function handleToggleOpen() {
    if (!open) {
      const base = parseIsoDate(value) || parseIsoDate(rangeStart) || new Date()
      setViewYear(base.getFullYear())
      setViewMonth(base.getMonth())
    }
    setOpen((prev) => !prev)
  }

  /** 팝오버 외부 클릭 또는 ESC 키 입력 시 달력을 닫는다. */
  useEffect(() => {
    if (!open) return undefined

    function handlePointerDown(event) {
      if (!rootRef.current?.contains(event.target)) {
        setOpen(false)
      }
    }
    function handleKeyDown(event) {
      if (event.key === 'Escape') {
        setOpen(false)
      }
    }

    document.addEventListener('pointerdown', handlePointerDown)
    document.addEventListener('keydown', handleKeyDown)
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown)
      document.removeEventListener('keydown', handleKeyDown)
    }
  }, [open])

  /** 이전 달 / 다음 달 이동 */
  function shiftMonth(delta) {
    const moved = new Date(viewYear, viewMonth + delta, 1)
    setViewYear(moved.getFullYear())
    setViewMonth(moved.getMonth())
  }

  /** 날짜 클릭 시 값을 반영하고 팝오버를 닫는다. */
  function handleSelectDate(iso) {
    onChange(iso)
    setOpen(false)
  }

  /** 연도 빠른 선택 목록 (현재 표시 연도 기준 앞뒤 5년) */
  const yearOptions = useMemo(() => {
    const list = []
    for (let y = viewYear - 5; y <= viewYear + 5; y++) {
      list.push(y)
    }
    return list
  }, [viewYear])

  const cells = useMemo(() => buildCalendarCells(viewYear, viewMonth), [viewYear, viewMonth])
  const hasValidRange = Boolean(rangeStart && rangeEnd && rangeStart <= rangeEnd)

  return (
      <div ref={rootRef} className="relative">
        {/* 입력 트리거 버튼 */}
        <button
            type="button"
            onClick={handleToggleOpen}
            aria-expanded={open}
            className={`flex w-full items-center justify-between gap-2 rounded-lg border bg-white px-3 py-2 text-left text-sm font-normal transition-colors outline-none ${
                open
                    ? 'border-brand ring-1 ring-brand'
                    : 'border-line hover:border-tool/60'
            }`}
        >
        <span className={value ? 'text-ink' : 'text-tool'}>
          {value ? formatDisplayDate(value) : placeholder}
        </span>
          <svg
              aria-hidden="true"
              viewBox="0 0 20 20"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.6"
              className="h-4 w-4 shrink-0 text-tool"
          >
            <rect x="3" y="4.5" width="14" height="12.5" rx="2" />
            <path d="M6.5 2.5v3M13.5 2.5v3M3 8.5h14" strokeLinecap="round" />
          </svg>
        </button>

        {/* 팝오버 달력 패널 */}
        {open && (
            <div className="absolute top-full left-0 z-30 mt-1.5 w-72 rounded-xl border border-line bg-white p-3.5 shadow-lg">
              {/* 상단 연·월 네비게이션 */}
              <div className="mb-3 flex items-center justify-between gap-1">
                <button
                    type="button"
                    onClick={() => shiftMonth(-1)}
                    aria-label="이전 달"
                    className="flex h-7 w-7 items-center justify-center rounded-lg border border-line text-sm font-semibold text-ink hover:bg-label"
                >
                  ‹
                </button>

                <div className="flex items-center gap-1.5">
                  <select
                      aria-label="연도 선택"
                      value={viewYear}
                      onChange={(e) => setViewYear(Number(e.target.value))}
                      className="rounded-md border border-line bg-white px-2 py-1 text-xs font-semibold text-ink outline-none focus:border-brand"
                  >
                    {yearOptions.map((y) => (
                        <option key={y} value={y}>
                          {y}년
                        </option>
                    ))}
                  </select>

                  <select
                      aria-label="월 선택"
                      value={viewMonth}
                      onChange={(e) => setViewMonth(Number(e.target.value))}
                      className="rounded-md border border-line bg-white px-2 py-1 text-xs font-semibold text-ink outline-none focus:border-brand"
                  >
                    {Array.from({ length: 12 }, (_, idx) => (
                        <option key={idx} value={idx}>
                          {idx + 1}월
                        </option>
                    ))}
                  </select>
                </div>

                <button
                    type="button"
                    onClick={() => shiftMonth(1)}
                    aria-label="다음 달"
                    className="flex h-7 w-7 items-center justify-center rounded-lg border border-line text-sm font-semibold text-ink hover:bg-label"
                >
                  ›
                </button>
              </div>

              {/* 요일 헤더 */}
              <div className="mb-1 grid grid-cols-7 text-center text-[11px] font-semibold">
                {WEEKDAYS.map((day, idx) => (
                    <span
                        key={day}
                        className={
                          idx === 0
                              ? 'py-1 text-rose-500'
                              : idx === 6
                                  ? 'py-1 text-blue-600'
                                  : 'py-1 text-tool'
                        }
                    >
                {day}
              </span>
                ))}
              </div>

              {/* 월별 최소 주 수(4~6주) 날짜 그리드 */}
              <div className="grid grid-cols-7 gap-y-0.5 text-center text-xs">
                {cells.map((cell) => {
                  const isSelected = value === cell.iso
                  const isRangeEdge = hasValidRange && (cell.iso === rangeStart || cell.iso === rangeEnd)
                  const isInRange = hasValidRange && cell.iso > rangeStart && cell.iso < rangeEnd
                  const isToday = cell.iso === todayIso
                  const isDisabled = Boolean(
                      (minDate && cell.iso < minDate) || (maxDate && cell.iso > maxDate)
                  )
                  const dayOfWeek = cell.date.getDay()

                  let cellStyle = 'text-ink hover:bg-label'
                  if (!cell.inCurrentMonth) {
                    cellStyle = 'text-slate-300 hover:bg-label/60'
                  } else if (dayOfWeek === 0) {
                    cellStyle = 'text-rose-500 hover:bg-rose-50'
                  } else if (dayOfWeek === 6) {
                    cellStyle = 'text-blue-600 hover:bg-blue-50'
                  }

                  if (isInRange) {
                    cellStyle = 'bg-blue-50 text-brand font-medium hover:bg-blue-100'
                  }
                  if (isRangeEdge && !isSelected) {
                    cellStyle = 'bg-brand/15 text-brand font-semibold'
                  }
                  if (isSelected) {
                    cellStyle = 'bg-brand text-white font-semibold hover:bg-brand-dark'
                  }

                  return (
                      <button
                          key={cell.iso}
                          type="button"
                          disabled={isDisabled}
                          onClick={() => handleSelectDate(cell.iso)}
                          className={`mx-auto flex h-8 w-8 items-center justify-center rounded-lg transition-colors disabled:cursor-not-allowed disabled:opacity-30 ${cellStyle} ${
                              isToday && !isSelected ? 'ring-1 ring-brand/60 font-semibold' : ''
                          }`}
                      >
                        {cell.date.getDate()}
                      </button>
                  )
                })}
              </div>

              {/* 하단 빠른 액션 */}
              <div className="mt-3 flex items-center justify-between border-t border-line pt-2.5 text-xs">
                <button
                    type="button"
                    onClick={() => {
                      onChange('')
                      setOpen(false)
                    }}
                    className="font-medium text-tool hover:text-ink"
                >
                  지우기
                </button>
                <button
                    type="button"
                    disabled={Boolean((minDate && todayIso < minDate) || (maxDate && todayIso > maxDate))}
                    onClick={() => handleSelectDate(todayIso)}
                    className="font-semibold text-brand hover:underline disabled:opacity-40"
                >
                  오늘 ({todayIso})
                </button>
              </div>
            </div>
        )}
      </div>
  )
}

export default DatePickerInput