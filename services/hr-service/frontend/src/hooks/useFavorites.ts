import { useSyncExternalStore } from 'react'
import { ApiError, showError } from '../api/client'
import { hrApi } from '../api/hrApi'

/**
 * 즐겨찾기한 화면 주소 목록 (제목 옆 ☆ → 왼쪽 메뉴 맨 위 "즐겨찾기").
 * 서버에 회원별로 저장한다. ☆ 를 누르면 한 건 추가·삭제하고, 서버가 돌려준 목록을 그대로 그린다
 * (저장 전에 미리 바꿔 그리지 않으므로 실패해도 되돌릴 것이 없다).
 * 로컬 개발(npm start)에서 서버가 401(로그인 토큰 없음)이면 이 브라우저(localStorage)에만 저장한다.
 */
const KEY = 'hr.favorites'
const listeners = new Set<() => void>()
let cached: string[] = []
let mode: 'server' | 'local' | 'unavailable' = 'unavailable'
let loadError: unknown = null
let queue: Promise<void> = Promise.resolve() // 빨리 여러 번 눌러도 앞 요청이 끝난 뒤 다음 요청을 보낸다

function readLocal(): string[] {
  try {
    const value = JSON.parse(localStorage.getItem(KEY) ?? '[]')
    return Array.isArray(value) ? value.filter((v) => typeof v === 'string') : []
  } catch {
    return [] // 값이 깨져 있으면 빈 목록
  }
}

function publish(list: string[]) {
  cached = list
  listeners.forEach((l) => l()) // 제목 옆 별과 왼쪽 메뉴를 함께 다시 그린다
}

async function load() {
  try {
    publish(await hrApi.favorites())
    mode = 'server'
  } catch (error) {
    if (import.meta.env.DEV && error instanceof ApiError && error.status === 401) {
      mode = 'local'
      publish(readLocal())
    } else {
      // 권한 없음·서버 꺼짐·토큰 만료: 화면을 열 때마다 알리지 않고, ☆ 를 누를 때 다시 읽어 보고 그래도 안 되면 알린다
      mode = 'unavailable'
      loadError = error
    }
  }
}
queue = load() // 앱을 열 때 한 번

// 이 창으로 돌아올 때 서버 목록을 다시 읽는다 (다른 탭·PC 에서 바꾼 것, 처음 불러오기 실패 — 서버 재시작 중 등)
window.addEventListener('focus', () => {
  if (mode !== 'local') queue = queue.then(load)
})

// 브라우저 저장일 때 다른 탭에서 바꾼 즐겨찾기도 반영 (null = 저장소 전체 삭제)
window.addEventListener('storage', (e) => {
  if (mode === 'local' && (e.key === null || e.key === KEY)) publish(readLocal())
})

async function toggle(path: string, remove: boolean) {
  if (mode === 'unavailable') {
    await load()
    if (mode === 'unavailable') return showError(loadError)
  }
  if (mode === 'local') {
    const next = remove ? cached.filter((p) => p !== path) : [...cached.filter((p) => p !== path), path]
    publish(next)
    try {
      localStorage.setItem(KEY, JSON.stringify(next))
    } catch {
      // 저장소가 막혀 있거나 가득 차면 이번 화면에서만 반영된다
    }
    return
  }
  try {
    if (remove) {
      await hrApi.removeFavorite(path)
      publish(cached.filter((p) => p !== path)) // 삭제는 204 (본문 없음)
    } else {
      publish(await hrApi.addFavorite(path))
    }
  } catch (error) {
    showError(error)
    await hrApi.favorites().then(publish, () => {}) // 다른 탭에서 바뀌었을 수도 있어 서버 목록으로 맞춘다
  }
}

export function toggleFavorite(path: string) {
  const remove = cached.includes(path) // 누른 순간 보이던 별 상태로 정한다 (빨리 두 번 눌러도 둘 다 '추가')
  queue = queue.then(() => toggle(path, remove)).catch(showError) // 예상 못 한 오류가 나도 다음 클릭이 동작하게
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

export function useFavorites(): string[] {
  return useSyncExternalStore(subscribe, () => cached)
}
