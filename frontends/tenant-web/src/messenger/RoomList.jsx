import { useState } from 'react'
import { NavLink } from 'react-router'
import Avatar from './Avatar'
import { formatBadge, formatListTime, previewOf } from './format'
import { useMessenger } from './messengerContext'

const ROW_CLASS =
  'flex items-center gap-3 px-4 py-3 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-brand'

/** 대화방 한 줄. onSelect 가 있으면(팝업) 주소를 바꾸지 않고 누른 방을 알려 주고, 없으면 /messenger/:id 로 이동한다. */
function RoomRow({ room, onSelect, selected }) {
  const badge = formatBadge(room.unreadCount)
  const memberCount = room.type === 'GROUP' ? room.members?.length : null
  const preview = previewOf(room.lastMessage)

  const body = (
    <>
      <Avatar name={room.name} system={room.type === 'SYSTEM'} />
      <span className="min-w-0 flex-1">
        <span className="flex items-baseline justify-between gap-2">
          <span className="truncate text-sm font-semibold text-ink">
            {room.name}
            {memberCount != null && <span className="ml-1 text-[11px] font-normal text-tool">{memberCount}</span>}
          </span>
          <span className="shrink-0 text-[11px] text-tool">{formatListTime(room.lastMessageAt)}</span>
        </span>
        <span className="mt-0.5 flex items-center justify-between gap-2">
          <span className="truncate text-xs text-tool">{preview || '대화를 시작해 보세요.'}</span>
          {badge && (
            <span
              className="shrink-0 rounded-full bg-check px-1.5 py-px text-[10px] font-semibold text-white"
              aria-label={`안 읽은 메시지 ${room.unreadCount}개`}
            >
              {badge}
            </span>
          )}
        </span>
      </span>
    </>
  )

  if (onSelect) {
    return (
      <button
        type="button"
        onClick={() => onSelect(room.id)}
        className={`${ROW_CLASS} w-full text-left ${selected ? 'bg-brand/10' : 'hover:bg-label'}`}
      >
        {body}
      </button>
    )
  }
  return (
    <NavLink
      to={`/messenger/${room.id}`}
      className={({ isActive }) => `${ROW_CLASS} ${isActive ? 'bg-brand/10' : 'hover:bg-label'}`}
    >
      {body}
    </NavLink>
  )
}

/**
 * 내 대화방 목록. 이름으로 거를 수 있다.
 * 팝업에서는 onSelectRoom(roomId)·activeRoomId 로 방을 고르고, headerExtra 에 팝업 조작 버튼을 받는다.
 */
function RoomList({ onNewRoom, onSelectRoom, activeRoomId, headerExtra }) {
  const { rooms, roomsStatus, reloadRooms } = useMessenger()
  const [keyword, setKeyword] = useState('')

  const needle = keyword.trim().toLowerCase()
  const visible = needle ? rooms.filter((room) => room.name?.toLowerCase().includes(needle)) : rooms

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex shrink-0 items-center justify-between gap-2 border-b border-line px-4 py-3">
        <h1 className="text-base font-bold text-ink">메신저</h1>
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={onNewRoom}
            className="rounded-lg bg-brand px-3 py-1.5 text-xs font-semibold text-white hover:bg-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
          >
            새 대화
          </button>
          {headerExtra}
        </div>
      </div>

      <div className="shrink-0 border-b border-line px-4 py-2">
        <input
          type="search"
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
          placeholder="대화방 이름 검색"
          aria-label="대화방 이름 검색"
          className="w-full rounded-lg border border-line px-2.5 py-1.5 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
        />
      </div>

      <div className="min-h-0 flex-1 overflow-y-auto">
        {roomsStatus === 'loading' && (
          <p role="status" className="p-4 text-center text-xs text-tool">
            불러오는 중…
          </p>
        )}

        {roomsStatus === 'error' && (
          <div role="alert" className="p-4 text-center text-xs text-tool">
            <p>대화방 목록을 불러오지 못했습니다.</p>
            <button
              type="button"
              onClick={reloadRooms}
              className="mt-2 rounded-md border border-line px-3 py-1 font-semibold text-ink hover:bg-label"
            >
              다시 불러오기
            </button>
          </div>
        )}

        {roomsStatus === 'ready' && visible.length === 0 && (
          <p className="p-6 text-center text-xs text-tool">
            {needle ? '검색 결과가 없습니다.' : '아직 대화방이 없습니다. 새 대화를 시작해 보세요.'}
          </p>
        )}

        {visible.length > 0 && (
          <ul>
            {visible.map((room) => (
              <li key={room.id}>
                <RoomRow room={room} onSelect={onSelectRoom} selected={room.id === activeRoomId} />
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  )
}

export default RoomList
