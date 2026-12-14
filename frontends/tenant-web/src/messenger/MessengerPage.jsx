/**
 * 메신저 화면. 왼쪽에 대화방 목록, 오른쪽에 선택한 방의 대화를 둔다.
 * 좁은 화면(모바일)에서는 한 번에 하나만 보여 준다.
 * 주소: /messenger (목록), /messenger/:roomId (대화)
 */

import { useLayoutEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import ChatPanel from './ChatPanel'
import { useMessenger } from './messengerContext'
import NewRoomModal from './NewRoomModal'
import RoomList from './RoomList'

const MIN_HEIGHT = 360

/** 화면 위쪽 여백(헤더)을 뺀 나머지 높이를 채운다. 목록과 대화가 각자 안에서 스크롤되게 한다. */
function useFillHeight(ref) {
  const [height, setHeight] = useState(undefined)
  useLayoutEffect(() => {
    function update() {
      const element = ref.current
      if (!element) return
      setHeight(Math.max(MIN_HEIGHT, window.innerHeight - element.getBoundingClientRect().top))
    }
    update()
    window.addEventListener('resize', update)
    return () => window.removeEventListener('resize', update)
  }, [ref])
  return height
}

function ConnectionBanner() {
  const { roomsStatus, connection, gaveUp, reconnect } = useMessenger()
  if (roomsStatus !== 'ready' || connection === 'open') return null

  if (gaveUp) {
    return (
      <div role="alert" className="flex items-center justify-between gap-3 bg-rose-50 px-4 py-2 text-xs text-rose-700">
        <span>실시간 연결에 실패했습니다. 메시지는 보낼 수 있지만 새 메시지가 바로 보이지 않을 수 있습니다.</span>
        <button type="button" onClick={reconnect} className="shrink-0 rounded-md border border-rose-300 px-2.5 py-1 font-semibold">
          다시 연결
        </button>
      </div>
    )
  }
  if (connection === 'closed') {
    return (
      <div role="status" className="bg-amber-50 px-4 py-2 text-xs text-amber-800">
        연결이 끊어졌습니다. 다시 연결하는 중…
      </div>
    )
  }
  return null
}

function MessengerPage() {
  const params = useParams()
  const navigate = useNavigate()
  const { roomsStatus } = useMessenger()
  const rootRef = useRef(null)
  const height = useFillHeight(rootRef)
  const [creating, setCreating] = useState(false)

  const parsed = Number(params.roomId)
  const roomId = Number.isInteger(parsed) && parsed > 0 ? parsed : null

  if (roomsStatus === 'unavailable') {
    return (
      <div className="p-8 text-sm text-tool">
        <h1 className="text-base font-bold text-ink">메신저</h1>
        <p className="mt-2">메신저를 사용할 수 없습니다. 권한이 없거나 로그인이 필요합니다.</p>
      </div>
    )
  }

  return (
    <div ref={rootRef} style={{ height }} className="flex min-h-0 flex-col">
      <ConnectionBanner />
      <div className="flex min-h-0 flex-1">
        <aside
          className={`${roomId ? 'hidden md:flex' : 'flex'} w-full shrink-0 flex-col border-r border-line bg-white md:w-80`}
        >
          <RoomList onNewRoom={() => setCreating(true)} />
        </aside>

        <section className={`${roomId ? 'flex' : 'hidden md:flex'} min-w-0 flex-1 flex-col bg-white`}>
          {roomId ? (
            <ChatPanel key={roomId} roomId={roomId} />
          ) : (
            <div className="grid flex-1 place-items-center p-6 text-center text-sm text-tool">
              <p>대화방을 선택하거나 새 대화를 시작해 보세요.</p>
            </div>
          )}
        </section>
      </div>

      {creating && (
        <NewRoomModal
          onClose={() => setCreating(false)}
          onCreated={(room) => {
            setCreating(false)
            navigate(`/messenger/${room.id}`)
          }}
        />
      )}
    </div>
  )
}

export default MessengerPage
