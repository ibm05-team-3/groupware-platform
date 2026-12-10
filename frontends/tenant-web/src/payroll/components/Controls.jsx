
import { useEffect, useId, useRef } from 'react'
import { Link } from 'react-router'
import Icon from '../../hr/components/Icon'
import { appUrl } from '../../tenantHost'
import { errorText } from '../errors'
import { labels, steps } from '../format'

const buttonBase = 'rounded border px-3 py-2 font-medium whitespace-nowrap disabled:opacity-40 disabled:cursor-not-allowed'
export const inputClass = 'min-w-0 w-full rounded border border-line bg-white px-2.5 py-1.5 outline-brand'

/** [버튼] 폼이나 툴바의 이벤트를 화면 핸들러에 전달한다. */
export function Button({ primary = false, children, type = 'button', ...props }) {
  return <button {...props} type={type} className={buttonBase + (primary
    ? ' border-brand bg-brand text-white hover:bg-brand-dark'
    : ' border-line bg-white text-tool hover:bg-label')}>{children}</button>
}

/** [엑셀] 인사관리 그리드 위 엑셀 버튼과 같은 회색 작은 버튼. */
export function ExcelButton({ children = '엑셀', type = 'button', ...props }) {
  return <button {...props} type={type} className="tool-button inline-flex h-6 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-tool px-2 text-[12px] text-white hover:bg-slate-600 disabled:cursor-not-allowed disabled:bg-slate-300">
    <Icon name="excel" size={12} />
    {children}
  </button>
}

/** [상단 버튼] 인사관리 조회·초기화·저장과 같은 크기·색·아이콘. */
export function HeaderButton({ icon, children, type = 'button', ...props }) {
  return <button {...props} type={type} className="inline-flex h-7 shrink-0 items-center gap-1 whitespace-nowrap rounded-[3px] bg-brand px-2.5 text-[12.5px] font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-slate-300">
    {icon && <Icon name={icon} size={13} />}
    {children}
  </button>
}

/** [도움말] 인사관리 제목 옆 ? 와 같은 설명창. 마우스를 올리거나 키보드로 포커스하면 열린다. */
function PageHelp({ lines }) {
  if (!lines?.length) return null
  return <span className="group relative ml-2 flex no-print">
    <button type="button" aria-label="도움말" aria-describedby="page-help"
      className="flex items-center rounded p-0.5 text-slate-300 hover:bg-slate-100 group-hover:text-brand group-focus-within:text-brand">
      <Icon name="help" size={18} />
    </button>
    <div className="absolute left-0 top-full z-50 hidden pt-2 group-hover:block group-focus-within:block">
      <div id="page-help" role="tooltip" className="w-[420px] rounded border border-line bg-white p-4 text-[13px] shadow-lg">
        <div className="mb-2 font-bold">도움말</div>
        <ul className="list-disc space-y-1 pl-5 text-ink/80">
          {lines.map((line) => <li key={line}>{line}</li>)}
        </ul>
      </div>
    </div>
  </span>
}

/** "급여 > 화면" 문자열이나 조각 배열을 인사관리 경로와 같은 칸으로 나눈다. */
function pathItems(path) {
  if (Array.isArray(path)) return path
  if (typeof path === 'string') return path.split(' > ').map((item) => item.trim()).filter(Boolean)
  return []
}

/** [화면 머리] 제목은 왼쪽, 경로는 인사관리와 같은 위치·크기로 오른쪽에 둔다. */
export function PageHeading({ path, title, meta, actions, help }) {
  const items = pathItems(path)
  return <header className="pt-4">
    <div className="flex items-center">
      <h1 className="text-[22px] font-extrabold tracking-tight">{title}</h1>
      <PageHelp lines={help} />
      {meta ? <span className="ml-2 flex items-center gap-2">{meta}</span> : null}
      {items.length > 0 && <div className="ml-auto flex shrink-0 items-center gap-1.5 text-xs text-ink/60">
        <Icon name="home" size={13} />
        {items.map((item, index) => (
          <span key={index} className="flex items-center gap-1.5">
            <Icon name="chevron" size={10} />
            <span className={index === items.length - 1 ? 'font-bold text-ink' : ''}>{item}</span>
          </span>
        ))}
      </div>}
    </div>
    {actions ? <div className="no-print mt-2 flex flex-wrap justify-end gap-1 [&_a]:inline-flex [&_a]:h-7 [&_a]:items-center [&_a]:rounded-[3px] [&_a]:px-2.5 [&_a]:py-0 [&_a]:text-[12.5px] [&_a]:font-semibold [&_button:not(.tool-button)]:inline-flex [&_button:not(.tool-button)]:h-7 [&_button:not(.tool-button)]:items-center [&_button:not(.tool-button)]:rounded-[3px] [&_button:not(.tool-button)]:px-2.5 [&_button:not(.tool-button)]:py-0 [&_button:not(.tool-button)]:text-[12.5px] [&_button:not(.tool-button)]:font-semibold">{actions}</div> : null}
  </header>
}

/** [조회 표] 인사관리 조회조건과 같은 위쪽 진한 선, 아래 구분선, 회색 라벨 칸. */
export function SearchPanel({ children }) {
  return <div className="mt-1.5 flex flex-wrap border-y border-t-ink/70 border-b-line">{children}</div>
}

export function SearchField({ label, children, fill = false }) {
  return <div className={'flex min-h-9 flex-1 items-stretch ' + (fill ? 'w-full min-w-0' : 'min-w-72')}>
    <div className="flex w-32 shrink-0 items-center justify-center border-r border-line bg-label px-2 text-center text-[12.5px] font-bold">{label}</div>
    <div className="flex min-w-0 flex-1 items-center gap-2 px-2 py-1">{children}</div>
  </div>
}

export const searchInputClass = 'h-7 w-full min-w-0 rounded-[3px] border border-line bg-white px-2 text-[12.5px] outline-none focus:border-brand'

/** [조건 칸] 라벨을 화면이 전달한 폼 입력과 연결한다. */
export function Field({ label, children, labelClass = 'w-[var(--payroll-label-width,6rem)]' }) {
  return <label className="flex min-w-0 items-stretch border border-line">
    <span className={'flex shrink-0 items-center justify-center whitespace-nowrap border-r border-line bg-label px-2.5 text-center font-semibold ' + labelClass}>{label}</span>
    <span className="min-w-0 flex-1 p-1">{children}</span>
  </label>
}

/** [배지] 상태 이름과 의미에 해당하는 팀 색을 표시한다. */
export function Badge({ status, tone, children }) {
  const classes = { progress: 'bg-brand text-white', complete: 'bg-brand/15 text-brand-dark', neutral: 'bg-label text-tool',
    warning: 'bg-check/20 text-ink', error: 'border border-check text-ink' }
  return <span className={'inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap '
    + classes[tone ?? (['CONFIRMED', 'SENT'].includes(status) ? 'neutral' : 'progress')]}>{children ?? labels[status] ?? status}</span>
}

/** [단계 막대] 서버의 완료 상태와 현재 보기를 표시하고, 열 수 있는 단계만 화면에 요청한다. */
export function StepBar({ actual, view, onSelect, payslipsPath, runPath, stages = steps, className = '' }) {
  const actualIndex = stages.findIndex(([key]) => key === actual)
  const current = actualIndex + Number(actual === 'CONFIRMED' || actual === 'SENT')
  return <ol className={'flex flex-wrap items-center gap-x-4 gap-y-2 border border-line bg-white px-4 py-3' + (className ? ' ' + className : '')}>
    {stages.map(([key, label], index) => {
      const selected = actual === 'SENT' ? false : actual === 'CONFIRMED' ? index === current : view === key
      const available = index <= actualIndex || (key === 'CONFIRMED' && actual === 'REVIEW')
      const destination = (key === 'SENT' && payslipsPath) || (index <= current && runPath)
      const className = 'flex items-center gap-2 ' + (selected ? 'font-bold' : index < current ? '' : 'text-tool')
      const content = <>
        <span className={'grid h-7 w-7 place-items-center rounded-full border '
          + (index <= current || selected ? 'border-brand bg-brand text-white' : 'border-line text-tool')}>{index + 1}</span>
        {label}
      </>
      return <li key={key} data-step-state={selected ? 'current' : index < current ? 'complete' : 'pending'} className="flex items-center gap-3">
        {index > 0 && <span aria-hidden="true" className={'hidden h-0.5 w-7 sm:block ' + (index <= current ? 'bg-brand' : 'bg-line')} />}
        {destination ? <Link to={destination} className={className + ' hover:underline'}
          aria-current={selected ? 'step' : undefined}
          aria-label={key === 'SENT' && actual === 'SENT' ? label + ' 완료' : label}>{content}</Link>
          : <button type="button" aria-current={selected ? 'step' : undefined} disabled={!!runPath || key === 'SENT' || !available}
            onClick={() => onSelect(key)} className={className}>{content}</button>}
      </li>
    })}
  </ol>
}

/** [숫자 상자] 정산 상세 API의 집계와 그 부가 표시를 렌더링한다. */
export function Metric({ label, value, note, emphasis = false }) {
  return <div className="border border-line bg-white px-4 py-3">
    <div className="text-tool">{label}</div>
    <div className={'my-1 text-2xl font-bold tabular-nums ' + (emphasis ? 'text-brand' : '')}>{value}</div>
    {note && <div className="text-xs text-tool">{note}</div>}
  </div>
}

/** [안내] 실패 코드를 표시하고 401일 때만 로그인으로 이동할 수 있게 한다. */
export function ErrorNotice({ error, className = '' }) {
  if (!error) return null
  return <div role="alert" className={'flex flex-wrap items-center gap-2 border border-check bg-check/10 p-3' + (className ? ' ' + className : '')}>
    {errorText(error)}
    {error.status === 401 && <a className="font-semibold text-brand underline" href={appUrl('/login', window.location)}>로그인</a>}
  </div>
}

/**
 * [팝업] 브라우저 모달에서 입력 검증 후 부모 저장 핸들러를 호출한다.
 * @param {{title: string, children: import('react').ReactNode, onClose: Function, onSubmit: Function, submit?: string, busy?: boolean}} props
 */
export function Dialog({ title, children, onClose, onSubmit, submit = '확인', busy = false }) {
  const dialog = useRef(null)
  const id = useId()
  useEffect(() => {
    const node = dialog.current
    node.showModal()
    return () => node.close()
  }, [])
  return <dialog ref={dialog} aria-labelledby={id} className="m-auto w-11/12 max-w-xl rounded-md border border-line bg-white p-0 text-ink shadow-lg backdrop:bg-ink/35"
    onCancel={(event) => { event.preventDefault(); if (!busy) onClose() }}>
    <form onSubmit={(event) => { event.preventDefault(); onSubmit(new FormData(event.currentTarget)) }}>
      <div className="flex items-center justify-between border-b border-line px-5 py-3">
        <h2 id={id} className="text-base font-bold text-brand">{title}</h2>
        <Button disabled={busy} onClick={onClose}>닫기</Button>
      </div>
      <div className="max-h-[65vh] space-y-3 overflow-auto px-5 py-4">{children}</div>
      <div className="flex justify-end gap-2 border-t border-line px-5 py-3">
        <Button disabled={busy} onClick={onClose}>취소</Button>
        <Button primary type="submit" disabled={busy}>{submit}</Button>
      </div>
    </form>
  </dialog>
}

/** [사유 팝업] 사유와 추가 폼 값을 같은 확인 이벤트로 넘긴다. */
export function ReasonDialog({ title, children, reason = '', ...props }) {
  return <Dialog title={title} {...props}>
    {children}
    <label className="block font-semibold">
      사유 <span className="text-tool">(필수)</span>
      <textarea name="reason" className={inputClass + ' mt-1'} required maxLength={500} rows={3} defaultValue={reason}
        onChange={(event) => event.target.setCustomValidity(event.target.value.trim() ? '' : '사유를 입력해 주세요.')} />
    </label>
  </Dialog>
}
