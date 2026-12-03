/** Launcher의 요청/대화 상태. 토큰은 다루지 않으며 마지막 대화 ID만 탭 저장소에 둔다. */
import { useState } from 'react'
export function useAiChat() {
  const [messages, setMessages] = useState([])
  return { messages, busy: false, progress: '', error: '', list() {}, reset() { setMessages([]) }, send() {} }
}
