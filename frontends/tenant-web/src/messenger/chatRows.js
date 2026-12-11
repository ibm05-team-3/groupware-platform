import { formatClock, formatDateDivider, isSameDay } from './format.js'

/**
 * 메시지 목록을 화면 줄로 바꾼다. 날짜가 바뀌면 구분선을 넣고,
 * 같은 사람이 같은 분에 보낸 연속 메시지는 이름·시각을 한 번만 보여 준다.
 * 보내는 중인 내 메시지(id 가 없고 localId 가 있다)도 같은 방식으로 이어 붙인다.
 *
 * members 를 주면(알림방 제외) 내 메시지마다 아직 안 읽은 사람을 센다.
 * - unreadBy / unreadNames : 아직 안 읽은 사람 수와 이름. 보내는 중이거나 상대가 없으면 null
 * - allRead                : 내가 보낸 마지막 메시지를 모두 읽었을 때만 true ("읽음" 문구용)
 */
export function buildChatRows(messages, me, members = null) {
  const others = (members ?? []).filter((member) => member.employeeId !== me)
  const rows = []
  for (let i = 0; i < messages.length; i += 1) {
    const message = messages[i]
    const previous = messages[i - 1]
    const next = messages[i + 1]
    const key = message.id ?? message.localId

    const newDay = !previous || !isSameDay(previous.createdAt, message.createdAt)
    if (newDay) rows.push({ kind: 'divider', key: `day-${key}`, label: formatDateDivider(message.createdAt) })

    const system = message.type === 'SYSTEM'
    const mine = !system && message.senderEmployeeId != null && message.senderEmployeeId === me

    const joinsPrevious =
      previous != null && !newDay && sameBurst(previous, message)
    const joinsNext = next != null && isSameDay(message.createdAt, next.createdAt) && sameBurst(message, next)

    const unreaders =
      mine && message.id != null && others.length > 0
        ? others.filter((member) => (member.lastReadMessageId ?? 0) < message.id)
        : null

    rows.push({
      kind: 'message',
      key: `msg-${key}`,
      message,
      mine,
      system,
      showName: !system && !mine && !joinsPrevious,
      showTime: !system && !joinsNext,
      unreadBy: unreaders ? unreaders.length : null,
      unreadNames: unreaders ? unreaders.map((member) => member.name) : [],
      allRead: false,
    })
  }

  // "읽음" 문구는 내가 보낸 마지막 메시지 하나에만 붙인다. 모든 메시지에 붙이면 화면이 어수선하다.
  for (let i = rows.length - 1; i >= 0; i -= 1) {
    const row = rows[i]
    if (row.kind === 'message' && row.mine && row.message.id != null) {
      row.allRead = row.unreadBy === 0
      break
    }
  }
  return rows
}

function sameBurst(a, b) {
  return (
    a.type !== 'SYSTEM' &&
    b.type !== 'SYSTEM' &&
    a.senderEmployeeId === b.senderEmployeeId &&
    formatClock(a.createdAt) === formatClock(b.createdAt)
  )
}
