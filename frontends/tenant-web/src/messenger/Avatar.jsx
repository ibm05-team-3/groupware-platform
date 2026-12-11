/** 이름 첫 글자 동그라미. 알림방은 종 모양 대신 '알' 한 글자로 구분한다. */
function Avatar({ name, size = 'md', system = false }) {
  const dimension = size === 'sm' ? 'h-7 w-7 text-xs' : 'h-10 w-10 text-sm'
  const tone = system ? 'bg-check/15 text-check' : 'bg-brand/10 text-brand'
  const initial = system ? '알' : String(name ?? '?').trim().slice(0, 1) || '?'
  return (
    <span className="relative inline-block shrink-0">
      <span className={`grid place-items-center rounded-full font-semibold ${dimension} ${tone}`} aria-hidden="true">
        {initial}
      </span>
    </span>
  )
}

export default Avatar
