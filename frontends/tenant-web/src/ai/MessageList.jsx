/** 답변 변경 → 하단 근처에서만 자동 스크롤. 위를 읽는 중에는 새 답변 버튼으로 이동한다. */
import { useEffect, useRef, useState } from 'react'
import Message from './Message.jsx'
import { Icon } from './icons.jsx'
export default function MessageList({ chat, children, visible = true }) {
  const scroll = useRef(null)
  const nearBottom = useRef(true)
  const [unread, setUnread] = useState(false)
  const last = chat.messages.at(-1)
  function bottom() {
    scroll.current.scrollTop = scroll.current.scrollHeight
    nearBottom.current = true
    setUnread(false)
  }
  useEffect(() => {
    if (!visible) return
    if (nearBottom.current)
      scroll.current.scrollTop = scroll.current.scrollHeight
    else if (last) {
      const frame = requestAnimationFrame(() => setUnread(true))
      return () => cancelAnimationFrame(frame)
    }
  }, [chat.messages, chat.progress, last, visible])
  return (
    <div className="relative min-h-0 flex-1" hidden={!visible}>
      <div
        ref={scroll}
        onScroll={(event) => {
          const element = event.currentTarget
          nearBottom.current =
            element.scrollHeight - element.scrollTop - element.clientHeight < 80
          if (nearBottom.current) setUnread(false)
        }}
        className="h-full overflow-y-auto px-5 py-6"
      >
        <div className="mx-auto w-full max-w-3xl min-h-full">
        {chat.messages.length
          ? chat.messages.map((message) => (
              <Message
                key={message.key ?? message.id}
                message={message}
                onError={chat.failed}
                progress={chat.progress}
              />
            ))
          : children}
        </div>
      </div>
      {unread && (
        <button
          onClick={bottom}
          className="absolute left-1/2 -translate-x-1/2 bottom-3 flex items-center gap-1 rounded-full border border-line bg-white px-3 py-2 text-xs text-brand"
        >
          <Icon name="down" />새 답변
        </button>
      )}
    </div>
  )
}
