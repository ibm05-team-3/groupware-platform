/**
 * 링키 아이콘 위에 쌓이는 메신저 아이콘. 누르면 그 자리에서 팝업이 꺼내지고, 다시 누르면 들어간다.
 * - 안 읽은 메시지 수를 아이콘에 배지로 보여 준다.
 * - 메신저 화면(/messenger)에서는 이미 화면 전체가 메신저이므로 아이콘을 두지 않는다.
 * - 링키 패널이 열리면 아이콘·팝업이 패널 왼쪽으로 비킨다. (위치 계산은 launcherLayout.js)
 * - 팝업 안쪽은 처음 열 때 불러오고, 아이콘에 마우스를 올리면 미리 불러 둔다.
 */

import { lazy, Suspense, useCallback, useEffect, useId, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { Icon } from '../ai/icons.jsx'
import { formatBadge } from './format'
import { launcherPosition, onMessengerPage } from './launcherLayout'
import { useMessenger } from './messengerContext'

const loadBody = () => import('./MessengerPopupBody')
const PopupBody = lazy(loadBody)

/** 들어가는 애니메이션(index.css 의 messenger-pop-out, 160ms)이 끝난 뒤에 떼어 낸다. */
const EXIT_MS = 180

function preload() {
  loadBody().catch(() => {})
}

/**
 * @param {{ linkyOpen?: boolean, mobile?: boolean, shift?: number }} props
 *   AiDock 가 알려 주는 링키 상태. shift 는 링키 패널이 열려 있을 때의 너비(px).
 */
function MessengerLauncher({ linkyOpen = false, mobile = false, shift = 0 }) {
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const { roomsStatus, unread } = useMessenger()
  const [shown, setShown] = useState(false) // 팝업이 화면에 있다. (들어가는 동안도 true)
  const [leaving, setLeaving] = useState(false)
  const [roomId, setRoomId] = useState(null)
  const buttonRef = useRef(null)
  const popupRef = useRef(null)
  const popupId = useId()

  // 권한이 없으면 메뉴처럼 숨기고, 링키가 화면을 다 덮는 좁은 화면에서도 숨긴다.
  const hidden = roomsStatus === 'unavailable' || onMessengerPage(pathname) || (mobile && linkyOpen)
  const open = shown && !leaving

  const close = useCallback((restoreFocus = true) => {
    setLeaving(true)
    if (restoreFocus) buttonRef.current?.focus({ preventScroll: true })
  }, [])
  const backToList = useCallback(() => setRoomId(null), [])

  // 숨겨지는 순간(메신저 화면으로 갔을 때 등) 팝업 상태를 비운다. 다시 나타날 때 열린 채로 돌아오지 않게 한다.
  const [wasHidden, setWasHidden] = useState(hidden)
  if (hidden !== wasHidden) {
    setWasHidden(hidden)
    if (hidden) {
      setShown(false)
      setLeaving(false)
    }
  }

  useEffect(() => {
    if (!leaving) return undefined
    const timer = setTimeout(() => {
      setShown(false)
      setLeaving(false)
    }, EXIT_MS)
    return () => clearTimeout(timer)
  }, [leaving])

  useEffect(() => {
    if (shown) popupRef.current?.focus({ preventScroll: true })
  }, [shown])

  // Esc 로 닫는다. 글을 쓰는 중(한글 조합 취소 포함)이거나 다른 창이 떠 있으면 건드리지 않는다.
  useEffect(() => {
    if (!open) return undefined
    function onKeyDown(event) {
      if (event.key !== 'Escape' || event.defaultPrevented) return
      if (event.target instanceof Element && event.target.closest('textarea, input')) return
      if (document.querySelector('[role="dialog"][aria-modal="true"]')) return
      close()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [open, close])

  if (hidden) return null

  const position = launcherPosition({ linkyOpen, shift })
  const badge = formatBadge(unread)

  function toggle() {
    if (open) {
      close()
    } else {
      setLeaving(false)
      setShown(true)
    }
  }

  // 아이콘 안의 두 그림이 서로 돌며 바뀐다. (메시지 ↔ 닫기)
  const iconBase = 'absolute transition-all duration-200 ease-out motion-reduce:transition-none'

  return (
    <>
      <button
        ref={buttonRef}
        type="button"
        title="메신저"
        aria-label={open ? '메신저 닫기' : unread > 0 ? `메신저 열기, 안 읽은 메시지 ${unread}개` : '메신저 열기'}
        aria-expanded={open}
        aria-controls={shown ? popupId : undefined}
        onClick={toggle}
        onPointerEnter={preload}
        onFocus={preload}
        style={{ bottom: position.fabBottom, right: position.fabRight }}
        className="group fixed z-40 flex h-12 w-12 items-center justify-center rounded-full border border-line bg-white text-brand shadow-lg transition-[bottom,right,background-color] duration-200 hover:bg-label motion-reduce:transition-none"
      >
        <span aria-hidden="true" className={`${iconBase} ${open ? 'scale-50 rotate-90 opacity-0' : 'scale-100 rotate-0 opacity-100'}`}>
          <Icon name="bubble" className="h-6 w-6" />
        </span>
        <span aria-hidden="true" className={`${iconBase} ${open ? 'scale-100 rotate-0 opacity-100' : 'scale-50 -rotate-90 opacity-0'}`}>
          <Icon name="close" className="h-5 w-5" />
        </span>
        {badge && !open && (
          <span
            aria-hidden="true"
            className="absolute -top-1 -right-1 grid h-[18px] min-w-[18px] place-items-center rounded-full bg-check px-1 text-[10px] leading-none font-semibold text-white ring-2 ring-white"
          >
            {badge}
          </span>
        )}
        {!open && (
          <span className="pointer-events-none absolute right-14 rounded-lg bg-ink px-3 py-1 text-sm whitespace-nowrap text-white opacity-0 transition-opacity group-hover:opacity-100">
            메신저
          </span>
        )}
      </button>

      {shown && (
        <div
          id={popupId}
          ref={popupRef}
          role="dialog"
          aria-label="메신저"
          tabIndex={-1}
          data-leaving={leaving ? 'true' : undefined}
          style={{ '--mx-bottom': `${position.popupBottom}px`, '--mx-right': `${position.popupRight}px` }}
          className="messenger-pop fixed right-[var(--mx-right)] bottom-[var(--mx-bottom)] z-40 flex h-[min(36rem,calc(100dvh_-_var(--mx-bottom)_-_5rem))] w-[24rem] flex-col overflow-hidden rounded-2xl border border-line bg-white shadow-2xl outline-none transition-[right,bottom] duration-200 motion-reduce:transition-none max-sm:inset-0 max-sm:z-50 max-sm:h-auto max-sm:w-auto max-sm:rounded-none max-sm:border-0"
        >
          <Suspense
            fallback={
              <p role="status" className="grid flex-1 place-items-center text-xs text-tool">
                불러오는 중…
              </p>
            }
          >
            <PopupBody
              roomId={roomId}
              onSelectRoom={setRoomId}
              onBack={backToList}
              onClose={() => close()}
              onExpand={() => navigate(roomId ? `/messenger/${roomId}` : '/messenger')}
              onNavigate={() => close(false)}
            />
          </Suspense>
        </div>
      )}
    </>
  )
}

export default MessengerLauncher
