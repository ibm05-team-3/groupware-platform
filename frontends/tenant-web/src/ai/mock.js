/** DEV+?aiMock=1에서만 로드되는 고정 시연. 실제 실행 요청은 보내지 않는다. */
const now = new Date()
const stamp = (days, hour, minute) =>
  new Date(
    now.getFullYear(),
    now.getMonth(),
    now.getDate() - days,
    hour,
    minute,
  ).toISOString()
let sessions = [
  {
    id: 'mock-session',
    title: '이번 달 급여명세서 확인',
    entryRoute: '/payroll',
    updatedAt: stamp(0, 18, 20),
  },
  {
    id: 'mock-leave',
    title: '남은 연차와 휴가 신청',
    entryRoute: '/attendance',
    updatedAt: stamp(0, 10, 5),
  },
  {
    id: 'mock-approval',
    title: '결재 대기 문서 확인',
    entryRoute: '/approvals',
    updatedAt: stamp(1, 17, 40),
  },
  {
    id: 'mock-members',
    title: '우리 팀 조직원 정보',
    entryRoute: '/members',
    updatedAt: stamp(3, 9, 0),
  },
  {
    id: 'mock-old',
    title: '지난달 업무 안내',
    updatedAt: new Date(
      now.getFullYear(),
      now.getMonth() - 1,
      15,
      11,
    ).toISOString(),
  },
  {
    id: 'mock-long',
    title:
      '매우 긴 대화 제목이 목록 너비를 넘어가도 한 줄로 잘리는지 확인하는 업무 기록입니다',
    entryRoute: '/iam',
    updatedAt: stamp(4, 15, 30),
  },
]
export async function mockRequest(path, options) {
  if (options.signal?.aborted) throw new DOMException('Aborted', 'AbortError')
  if (path) {
    if (options.method === 'DELETE') {
      const id = decodeURIComponent(path.split('/')[2])
      sessions = sessions.filter((item) => item.id !== id)
      return new Response(null, { status: 204 })
    }
    if (path.includes('confirmations'))
      return Response.json({
        status:
          JSON.parse(options.body).decision === 'CONFIRM'
            ? 'EXECUTED'
            : 'CANCELLED',
        result: { text: '시연 결과' },
      })
    if (path.includes('feedback'))
      return Response.json({ feedback: JSON.parse(options.body).feedback })
    if (path.includes('/messages')) {
      const id = decodeURIComponent(path.split('/')[2])
      const title =
        sessions.find((item) => item.id === id)?.title || '시연 대화'
      return Response.json({
        items: [
          { id: 1, role: 'USER', content: `${title} 알려줘`, cards: [] },
          {
            id: 2,
            role: 'ASSISTANT',
            content: `${title}에 관한 저장된 시연 답변입니다.`,
            cards:
              id === 'mock-leave'
                ? [
                    {
                      type: 'confirm',
                      description: '저장된 휴가 확인 요청',
                      args: { days: 3 },
                    },
                  ]
                : [],
          },
        ],
      })
    }
    return Response.json({ items: sessions })
  }
  const events = [
    ['run', { sessionId: 'mock-session' }],
    ...[
      'CLASSIFY',
      'PLAN',
      'DISPATCH',
      'EXECUTE',
      'MEMORY',
      'MERGE',
      'MONITOR',
    ].map((stage) => ['step', { stage }]),
    ['delta', { text: '시연용 답변입니다. ' }],
    ['delta', { text: '아래 카드에서 내용을 확인해 주세요.' }],
    [
      'card',
      {
        type: 'table',
        columns: ['항목', '값'],
        rows: [{ 항목: '잔여 연차', 값: 3 }],
      },
    ],
    ['card', { type: 'shortcut', title: '급여 화면', path: '/payroll' }],
    [
      'card',
      { type: 'citation', title: '시연 근거', url: 'https://example.com' },
    ],
    [
      'card',
      {
        type: 'confirm',
        confirmationId: 'mock',
        description: '시연 확인 요청',
        args: { days: 3 },
        expiresAt: new Date(Date.now() + 60000).toISOString(),
      },
    ],
    ['done', { status: 'SUCCESS', messageId: 1 }],
  ]
  let timer
  const body = new ReadableStream({
    start(controller) {
      let i = 0
      const tick = () => {
        if (i === events.length) {
          controller.close()
          return
        }
        const [event, data] = events[i++]
        controller.enqueue(
          new TextEncoder().encode(
            `event: ${event}\r\ndata: ${JSON.stringify(data)}\r\n\r\n`,
          ),
        )
        timer = setTimeout(tick, 180)
      }
      options.signal?.addEventListener(
        'abort',
        () => {
          clearTimeout(timer)
          try {
            controller.error(new DOMException('Aborted', 'AbortError'))
          } catch {
            /* 이미 닫힌 스트림. */
          }
        },
        { once: true },
      )
      tick()
    },
    cancel() {
      clearTimeout(timer)
    },
  })
  return new Response(body, {
    headers: { 'Content-Type': 'text/event-stream' },
  })
}
