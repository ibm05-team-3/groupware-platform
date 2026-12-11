/** 회사 main과 링키를 헤더 아래 병렬 배치한다. 포인터/키보드 너비 변경 → 로컬 저장소의 너비만 보존한다. */
import { useEffect, useRef, useState } from 'react'
import AiPanel from './AiPanel.jsx'
import { ASSISTANT_NAME } from './assistant.js'
import { clampWidth, DEFAULT_WIDTH, widthRange } from './layout.js'
import { Icon } from './icons.jsx'

/**
 * floating: 링키 아이콘 주변에 띄울 것(예: 메신저 아이콘)을 그리는 함수.
 * 링키 패널이 열렸는지·좁은 화면인지·패널 너비를 알려 주어 서로 겹치지 않게 한다.
 */
export default function AiDock({ children, floating }) {
  const [open, setOpen] = useState(false)
  const [containerWidth, setContainerWidth] = useState(() => window.innerWidth)
  const [height, setHeight] = useState(() => window.innerHeight)
  const [width, setWidth] = useState(() => {
    try {
      return clampWidth(
        localStorage.getItem('ai:dock-width'),
        Math.max(768, window.innerWidth),
      )
    } catch {
      return clampWidth(null, window.innerWidth)
    }
  })
  const [dragging, setDragging] = useState(false)
  const container = useRef(null)
  const mobile = containerWidth < 768
  const range = widthRange(containerWidth)
  const actualWidth = clampWidth(width, containerWidth)

  useEffect(() => {
    const observer = new ResizeObserver((entries) => {
      const available = entries[0].contentRect.width
      setContainerWidth(available)
      if (available >= 768)
        setWidth((previous) => clampWidth(previous, available))
      setHeight(
        Math.max(
          0,
          window.innerHeight - container.current.getBoundingClientRect().top,
        ),
      )
    })
    observer.observe(container.current)
    const resize = () =>
      setHeight(
        Math.max(
          0,
          window.innerHeight - container.current.getBoundingClientRect().top,
        ),
      )
    window.addEventListener('resize', resize)
    return () => {
      observer.disconnect()
      window.removeEventListener('resize', resize)
    }
  }, [])
  useEffect(() => {
    if (!mobile) {
      try {
        localStorage.setItem('ai:dock-width', String(actualWidth))
      } catch {
        /* 저장 불가여도 도킹은 가능하다. */
      }
    }
  }, [actualWidth, mobile])
  useEffect(() => {
    if (!dragging) return
    const selection = document.body.style.userSelect
    const cursor = document.body.style.cursor
    document.body.style.userSelect = 'none'
    document.body.style.cursor = 'col-resize'
    return () => {
      document.body.style.userSelect = selection
      document.body.style.cursor = cursor
    }
  }, [dragging])
  function changeWidth(value) {
    setWidth(clampWidth(value, containerWidth))
  }
  function move(event) {
    if (!event.currentTarget.hasPointerCapture(event.pointerId)) return
    changeWidth(container.current.getBoundingClientRect().right - event.clientX)
  }
  function finish(event) {
    if (event.currentTarget.hasPointerCapture(event.pointerId))
      event.currentTarget.releasePointerCapture(event.pointerId)
    setDragging(false)
  }
  const transition = dragging
    ? ''
    : 'transition-[width] duration-200 motion-reduce:transition-none'
  return (
    <div
      ref={container}
      style={{ height, maxHeight: height }}
      className={`relative flex min-h-0 shrink-0 overflow-hidden ${dragging ? 'select-none' : ''}`}
    >
      <div
        className="min-h-0 min-w-0 flex-1 overflow-y-auto"
        inert={mobile && open ? true : undefined}
      >
        {children}
      </div>
      <div
        className={`relative flex h-full shrink-0 ${transition} ${open && !mobile ? 'border-l border-line' : ''} ${mobile && open ? 'fixed inset-0 z-50 bg-white' : ''}`}
        style={{ width: open ? (mobile ? containerWidth : actualWidth) : 0 }}
      >
        {open && !mobile && (
          <div
            role="separator"
            aria-label={`${ASSISTANT_NAME} 패널 너비`}
            aria-orientation="vertical"
            aria-valuemin={Math.round(range.min)}
            aria-valuemax={Math.round(range.max)}
            aria-valuenow={Math.round(actualWidth)}
            tabIndex={0}
            className="absolute inset-y-0 -left-1 z-10 w-2 cursor-col-resize touch-none hover:bg-brand/10 focus-visible:bg-brand/10 focus-visible:outline-brand"
            onPointerDown={(event) => {
              event.currentTarget.setPointerCapture(event.pointerId)
              setDragging(true)
            }}
            onPointerMove={move}
            onPointerUp={finish}
            onPointerCancel={finish}
            onLostPointerCapture={() => setDragging(false)}
            onDoubleClick={() => changeWidth(DEFAULT_WIDTH)}
            onKeyDown={(event) => {
              if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
                event.preventDefault()
                changeWidth(
                  actualWidth + (event.key === 'ArrowLeft' ? 16 : -16),
                )
              }
            }}
          />
        )}
        <div
          className="h-full w-full min-w-0 overflow-hidden"
          inert={!open ? true : undefined}
          aria-hidden={!open}
        >
          <AiPanel
            open={open}
            setOpen={setOpen}
            expanded={actualWidth >= range.max - 1}
            onExpand={() =>
              changeWidth(
                actualWidth >= range.max - 1 ? DEFAULT_WIDTH : range.max,
              )
            }
          />
        </div>
      </div>
      {!open && (
        <button
          type="button"
          title={ASSISTANT_NAME}
          aria-label={`${ASSISTANT_NAME} 열기`}
          onClick={() => setOpen(true)}
          className="group fixed bottom-6 right-6 z-40 flex h-14 w-14 items-center justify-center rounded-full bg-brand text-white shadow-lg hover:bg-brand-dark"
        >
          <Icon name="sparkle" className="h-6 w-6" />
          <span className="pointer-events-none absolute right-16 rounded-lg bg-ink px-3 py-1 text-sm whitespace-nowrap opacity-0 group-hover:opacity-100">
            {ASSISTANT_NAME}
          </span>
        </button>
      )}
      {floating?.({ linkyOpen: open, mobile, shift: open && !mobile ? actualWidth : 0 })}
    </div>
  )
}
