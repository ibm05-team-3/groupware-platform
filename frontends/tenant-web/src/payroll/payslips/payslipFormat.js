
/** 명세서 API의 종류·상태·일시를 표와 문서에 표시한다. */
const extraLabels = { BONUS: '상여', INCENTIVE: '성과급', RETRO: '소급' }
export const runKind = ({ runType, extraKind }) => runType === 'EXTRA' ? (extraLabels[extraKind] ?? '추가 급여') : '정기'
export const slipStatuses = {
  NOT_SENT: { label: '미발송', tone: 'neutral' },
  SENT: { label: '발송', tone: 'progress' },
  READ: { label: '열람', tone: 'complete' },
  FAILED: { label: '실패', tone: 'error' },
}
const timestamp = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
})
export function localTime(value) {
  const date = Date.parse(value)
  return Number.isFinite(date) ? timestamp.format(date) : '—'
}

export const isSendable = ({ status }) => status === 'NOT_SENT' || status === 'FAILED'
