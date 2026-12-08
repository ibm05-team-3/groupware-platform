/** 화면에서 쓰는 작은 아이콘들 (외부 아이콘 라이브러리 없이 SVG 로) */
const paths: Record<string, string> = {
  print: 'M6 9V3h12v6M6 18H4a1 1 0 0 1-1-1v-6a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v6a1 1 0 0 1-1 1h-2M7 14h10v7H7z',
  save: 'M5 3h11l5 5v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM7 3v6h8V3M7 21v-7h10v7',
  search: 'M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM21 21l-4.5-4.5',
  reset: 'M4 12a8 8 0 1 0 2.3-5.6M4 4v4h4',
  plus: 'M12 5v14M5 12h14',
  minus: 'M5 12h14',
  excel: 'M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9zM14 3v6h6M8.5 12.5l4 5M12.5 12.5l-4 5',
  check: 'M5 12l5 5 9-10',
  cancel: 'M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM9 9l6 6M15 9l-6 6',
  copy: 'M9 9h10v12H9zM5 15H4V3h12v1',
  star: 'M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z',
  help: 'M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6V14M12 17.5v.01',
  bookmark: 'M6 3h12v18l-6-4-6 4z',
  home: 'M3 11l9-8 9 8M5 9.5V21h14V9.5',
  chevron: 'M9 6l6 6-6 6',
  down: 'M6 9l6 6 6-6',
  user: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0',
  bell: 'M6 16V11a6 6 0 1 1 12 0v5l2 2H4zM10 20a2 2 0 0 0 4 0',
  calendar: 'M4 6h16v15H4zM4 10h16M8 3v4M16 3v4',
  org: 'M12 3v5M5 13v-2h14v2M12 8v3M3 13h4v4H3zM10 13h4v4h-4zM17 13h4v4h-4z',
  mail: 'M3 6h18v12H3zM3 6l9 7 9-7',
  chat: 'M4 5h16v11H8l-4 4z',
  refresh: 'M20 12a8 8 0 1 1-2.3-5.6M20 4v4h-4',
  upload: 'M12 16V4M7 9l5-5 5 5M4 20h16',
}

export default function Icon({ name, size = 14, className = '' }: { name: keyof typeof paths | string; size?: number; className?: string }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      aria-hidden="true"
    >
      <path d={paths[name] ?? ''} />
    </svg>
  )
}
