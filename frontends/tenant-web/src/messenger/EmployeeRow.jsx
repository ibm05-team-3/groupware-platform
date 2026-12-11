import Avatar from './Avatar'

/** 새 대화창의 직원 한 줄. 1:1 은 누르면 바로 열리고, 그룹은 체크 표시가 붙는다. */
function EmployeeRow({ employee, mode, checked, disabled, onPick, meta, indent = 6 }) {
  return (
    <button
      type="button"
      disabled={disabled}
      aria-pressed={mode === 'GROUP' ? checked : undefined}
      onClick={() => onPick(employee)}
      style={{ paddingLeft: indent }}
      className={`flex w-full items-center gap-2.5 rounded-md py-1.5 pr-1.5 text-left disabled:cursor-wait ${
        checked ? 'bg-brand/10' : 'hover:bg-label'
      }`}
    >
      <Avatar name={employee.name} size="sm" />
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-semibold text-ink">
          {employee.name}
          {employee.empNo && <span className="ml-1.5 text-[11px] font-normal text-tool">{employee.empNo}</span>}
        </span>
        <span className="block truncate text-[11px] text-tool">{meta || '소속 없음'}</span>
      </span>
      {mode === 'GROUP' && (
        <span
          aria-hidden="true"
          className={`grid h-4 w-4 shrink-0 place-items-center rounded border text-[10px] ${
            checked ? 'border-brand bg-brand text-white' : 'border-line bg-white'
          }`}
        >
          {checked ? '✓' : ''}
        </span>
      )}
    </button>
  )
}

export default EmployeeRow
