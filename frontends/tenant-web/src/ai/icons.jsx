/** 라이브러리 없는 SVG 아이콘. 의미/접근성 이름은 호출 버튼이 제공한다. */
const paths = {
  bubble: 'M21 11a8 8 0 0 1-8 8H7l-5 3 2-6a8 8 0 1 1 17-5Z',
  search: 'M20 20l-5-5M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z',
  sparkle: 'm12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5L12 3Z',
  history: 'M3 11a9 9 0 1 1 2 7M3 4v7h7M12 7v5l3 2',
  new: 'M12 5v14M5 12h14',
  expand: 'M9 3H3v6m12-6h6v6M3 15v6h6m12-6v6h-6',
  shrink: 'M3 9h6V3m12 6h-6V3M9 21v-6H3m12 6v-6h6',
  close: 'm6 6 12 12M6 18 18 6',
  send: 'm5 12 7-7 7 7M12 5v14',
  stop: 'M6 6h12v12H6z',
  like: 'M7 10v11H3V10h4Zm0 0 5-8c3 0 2 5 1 7h6l2 2-2 9H7',
  dislike: 'M7 14V3H3v11h4Zm0 0 5 8c3 0 2-5 1-7h6l2-2-2-9H7',
  copy: 'M9 9h12v12H9zM15 9V3H3v12h6',
  trash: 'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
  back: 'm14 5-7 7 7 7M7 12h14',
  arrow: 'M4 12h16m-6-6 6 6-6 6',
  down: 'M12 4v16m-6-6 6 6 6-6',
  check: 'm5 12 4 4L19 6',
}
export function Icon({ name, className = 'h-4 w-4', filled = false }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      className={className}
      fill={filled ? 'currentColor' : 'none'}
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={paths[name] || paths.sparkle} />
    </svg>
  )
}
export function IconButton({ name, label, className = '', ...props }) {
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      className={`inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-tool hover:bg-label focus-visible:outline-brand disabled:opacity-40 ${className}`}
      {...props}
    >
      <Icon name={name} />
    </button>
  )
}
