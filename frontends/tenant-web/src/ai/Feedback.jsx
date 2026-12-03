/** 평가 선택 → 기존 피드백 API. 요청 중 ref로 중복 차단하고 실패 시 이전 선택으로 복원한다. */
import { useRef, useState } from 'react'
import { json } from './api.js'
import { Icon } from './icons.jsx'
export default function Feedback({ message, onError }) {
  const [vote, setVote] = useState(message.feedback)
  const [pending, setPending] = useState(false)
  const lock = useRef(false)
  async function choose(value) {
    if (lock.current) return
    lock.current = true
    const previous = vote
    setVote(value)
    setPending(true)
    try {
      await json(`/messages/${message.id}/feedback`, {
        method: 'POST',
        body: JSON.stringify({ feedback: value }),
      })
    } catch (error) {
      setVote(previous)
      onError(error)
    } finally {
      lock.current = false
      setPending(false)
    }
  }
  return (
    <>
      {['UP', 'DOWN'].map((value) => (
        <button
          key={value}
          title={value === 'UP' ? '좋아요' : '싫어요'}
          aria-label={value === 'UP' ? '좋아요' : '싫어요'}
          aria-pressed={vote === value}
          disabled={pending}
          onClick={() => choose(value)}
          className={`flex h-8 w-8 items-center justify-center rounded-full hover:bg-label ${vote === value ? 'text-brand' : 'text-tool'}`}
        >
          <Icon
            name={value === 'UP' ? 'like' : 'dislike'}
            filled={vote === value}
          />
        </button>
      ))}
    </>
  )
}
