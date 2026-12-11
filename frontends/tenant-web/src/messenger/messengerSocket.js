/**
 * 메신저 WebSocket 연결 관리. 화면(React)과 분리해 둔다.
 *
 * - 연결이 끊기면 1초부터 30초까지 늘려 가며 다시 연결한다. (토큰 만료 close 4401 은 바로 다시 연결)
 * - 25초마다 ping 을 보낸다. 서버는 90초 동안 프레임이 없으면 끊는다.
 * - 한 번도 열리지 못한 채 연속으로 실패하면 멈추고 onGiveUp 을 부른다. (권한이 없거나 게이트웨이가 막은 경우)
 *   브라우저는 WebSocket 접속이 거절된 HTTP 상태를 알려 주지 않아서 횟수로 판단한다.
 * - 처음이 아닌 ready 가 오면 onReconnected 를 불러, 끊긴 동안의 메시지를 REST 로 채우게 한다.
 */

/** 서버가 토큰 만료로 닫을 때의 close code. 게이트웨이가 쿠키로 새 토큰을 만들어 주므로 바로 다시 연결하면 된다. */
export const CLOSE_TOKEN_EXPIRED = 4401
export const PING_INTERVAL_MS = 25_000
export const BACKOFF_BASE_MS = 1_000
export const BACKOFF_MAX_MS = 30_000
export const GIVE_UP_AFTER_FAILURES = 6

const OPEN = 1

/** 재시도 대기 시간. 시도가 늘수록 두 배씩 커지고, 서버가 몰리지 않게 절반~전부 사이로 흩뜨린다. */
export function backoffDelay(attempt, random = Math.random) {
  const base = Math.min(BACKOFF_MAX_MS, BACKOFF_BASE_MS * 2 ** attempt)
  return Math.round(base * (0.5 + random() * 0.5))
}

export function createMessengerSocket({
  url,
  onEvent,
  onStatus,
  onReconnected,
  onGiveUp,
  WebSocketImpl = globalThis.WebSocket,
  random = Math.random,
}) {
  let socket = null
  let pingTimer = null
  let retryTimer = null
  let attempt = 0
  let failures = 0
  let stopped = false
  let everReady = false

  function stopPing() {
    clearInterval(pingTimer)
    pingTimer = null
  }

  function startPing() {
    stopPing()
    pingTimer = setInterval(() => send({ type: 'ping' }), PING_INTERVAL_MS)
  }

  function scheduleRetry(immediate) {
    clearTimeout(retryTimer)
    const delay = immediate ? 0 : backoffDelay(attempt, random)
    attempt += 1
    retryTimer = setTimeout(connect, delay)
  }

  function connect() {
    if (stopped || socket) return
    clearTimeout(retryTimer)
    retryTimer = null
    onStatus?.('connecting')

    let current
    try {
      current = new WebSocketImpl(url)
    } catch {
      failures += 1
      scheduleRetry(false)
      return
    }
    socket = current
    let opened = false

    current.onopen = () => {
      opened = true
      attempt = 0
      failures = 0
      startPing()
    }

    current.onmessage = (event) => {
      let frame
      try {
        frame = JSON.parse(event.data)
      } catch {
        return
      }
      if (!frame || typeof frame.type !== 'string' || frame.type === 'pong') return
      if (frame.type === 'ready') {
        const reconnected = everReady
        everReady = true
        onStatus?.('open')
        onEvent?.(frame)
        if (reconnected) onReconnected?.()
        return
      }
      onEvent?.(frame)
    }

    // 오류가 나면 이어서 close 가 온다. 재시도는 close 에서만 한다.
    current.onerror = () => {}

    current.onclose = (event) => {
      if (socket !== current) return
      socket = null
      stopPing()
      onStatus?.('closed')
      if (stopped) return

      failures = opened ? 0 : failures + 1
      if (failures >= GIVE_UP_AFTER_FAILURES) {
        onGiveUp?.()
        return
      }
      scheduleRetry(event?.code === CLOSE_TOKEN_EXPIRED)
    }
  }

  function send(payload) {
    if (!socket || socket.readyState !== OPEN) return false
    try {
      socket.send(JSON.stringify(payload))
      return true
    } catch {
      return false
    }
  }

  /** 기다리지 않고 지금 다시 연결한다. (네트워크 복구, 탭 복귀, 사용자의 '다시 연결') */
  function reconnectNow() {
    if (stopped || socket) return
    clearTimeout(retryTimer)
    attempt = 0
    failures = 0
    connect()
  }

  function close() {
    stopped = true
    clearTimeout(retryTimer)
    retryTimer = null
    stopPing()
    const current = socket
    socket = null
    if (current) {
      try {
        current.close(1000)
      } catch {
        // 이미 닫힘
      }
    }
  }

  return { connect, send, reconnectNow, close }
}
