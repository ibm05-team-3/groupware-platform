import type { ReactNode } from 'react'
import type { Option } from '../grid/columns'
import { inputClass } from './ui'

/**
 * 표 모양 입력 폼 부품 (인사정보·발령등록에서 같이 쓴다).
 * 부모를 CSS grid(예: grid-cols-[90px_1fr_90px_1fr]) 로 두고 Label·Cell 을 차례로 넣는다.
 */

/** 빈 문자열 → null (선택 안 함) */
export const nullIfEmpty = (value: string) => (value === '' ? null : value)

export function Label({ children, required }: { children: ReactNode; required?: boolean }) {
  return (
    <div className="flex items-center justify-center border-b border-r border-line bg-label px-2 text-center text-[12.5px] font-bold">
      {children}
      {required && <span className="ml-0.5 text-red-500">*</span>}
    </div>
  )
}

/** span: 차지할 칸 수. 화면 폭에 따라 칸 수가 바뀌어야 하면 spanClass 로 Tailwind 클래스(예: col-span-3 2xl:col-span-7)를 준다 */
export function Cell({ children, span = 1, spanClass }: { children: ReactNode; span?: number; spanClass?: string }) {
  return (
    <div
      className={`flex items-center gap-1 border-b border-r border-line px-1.5 py-1 ${spanClass ?? ''}`}
      style={spanClass ? undefined : { gridColumn: `span ${span}` }}
    >
      {children}
    </div>
  )
}

export function Select({
  value,
  options,
  onChange,
  disabled,
}: {
  value: string | number | null
  options: Option[]
  onChange: (value: string | null) => void
  disabled?: boolean
}) {
  return (
    <select className={`${inputClass} w-full`} value={value ?? ''} disabled={disabled} onChange={(e) => onChange(nullIfEmpty(e.target.value))}>
      <option value="" />
      {/* 미사용 코드는 목록에서 숨긴다. 단 이미 저장된 값이면 그 항목만 남겨 이름이 보이게 (새로 고를 수는 없음) */}
      {options
        .filter((o) => !o.disabled || String(o.value) === String(value))
        .map((o) => (
          <option key={o.value} value={o.value} disabled={o.disabled}>{o.label}</option>
        ))}
    </select>
  )
}

export function Text({ value, onChange, disabled, type = 'text' }: { value: string | null; onChange: (v: string | null) => void; disabled?: boolean; type?: string }) {
  return <input type={type} className={`${inputClass} w-full`} value={value ?? ''} disabled={disabled} onChange={(e) => onChange(nullIfEmpty(e.target.value))} />
}

/** 읽기 전용 칸 */
export function ReadOnly({ value }: { value: string | number | null | undefined }) {
  return <input className={`${inputClass} w-full`} value={value ?? ''} disabled readOnly />
}
