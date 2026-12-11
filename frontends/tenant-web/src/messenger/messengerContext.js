import { createContext, useContext } from 'react'

export const MessengerContext = createContext(null)

/** MessengerProvider 안에서 메신저 상태와 동작을 꺼낸다. */
export function useMessenger() {
  const value = useContext(MessengerContext)
  if (!value) throw new Error('useMessenger 는 MessengerProvider 안에서만 쓸 수 있습니다.')
  return value
}
