/**
 * 메신저 팝업의 안쪽. 대화방 목록과 대화를 주소 이동 없이 갈아 끼운다.
 * 아이콘·열고 닫는 동작은 MessengerLauncher 가 맡고, 이 파일은 처음 열 때 한 번 불러온다.
 */

import { useState } from 'react'
import { IconButton } from '../ai/icons.jsx'
import ChatPanel from './ChatPanel'
import NewRoomModal from './NewRoomModal'
import RoomList from './RoomList'

function MessengerPopupBody({ roomId, onSelectRoom, onBack, onClose, onExpand, onNavigate }) {
  const [creating, setCreating] = useState(false)
  const closeButton = <IconButton name="close" label="메신저 닫기" onClick={onClose} />

  return (
    <>
      {roomId ? (
        <ChatPanel key={roomId} roomId={roomId} onBack={onBack} onNavigate={onNavigate} headerExtra={closeButton} />
      ) : (
        <RoomList
          onNewRoom={() => setCreating(true)}
          onSelectRoom={onSelectRoom}
          headerExtra={
            <>
              <IconButton name="expand" label="전체 화면으로 열기" onClick={onExpand} />
              {closeButton}
            </>
          }
        />
      )}

      {creating && (
        <NewRoomModal
          onClose={() => setCreating(false)}
          onCreated={(room) => {
            setCreating(false)
            onSelectRoom(room.id)
          }}
        />
      )}
    </>
  )
}

export default MessengerPopupBody
