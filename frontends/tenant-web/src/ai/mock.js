/** DEV+?aiMock=1에서만 로드되는 고정 시연. 실제 실행 요청은 보내지 않는다. */
export async function mockRequest(path, options) {
  if (options.signal?.aborted) throw new DOMException('Aborted','AbortError')
  if (path) return Response.json(path.includes('confirmations') ? { status:JSON.parse(options.body).decision === 'CONFIRM' ? 'EXECUTED':'CANCELLED', result:{ text:'시연 결과' } } : { items:[] })
  const events = [['run',{sessionId:'mock-session'}], ...['CLASSIFY','PLAN','DISPATCH','EXECUTE','MEMORY','MERGE','MONITOR'].map(stage => ['step',{stage}]),
    ['delta',{text:'시연용 답변입니다. '}], ['delta',{text:'아래 카드에서 내용을 확인해 주세요.'}],
    ['card',{type:'table',columns:['항목','값'],rows:[{항목:'잔여 연차',값:3}]}], ['card',{type:'shortcut',title:'급여 화면',path:'/payroll'}],
    ['card',{type:'citation',title:'시연 근거',url:'https://example.com'}], ['card',{type:'confirm',confirmationId:'mock',description:'시연 확인 요청',args:{days:3},expiresAt:new Date(Date.now()+60000).toISOString()}], ['done',{status:'SUCCESS',messageId:1}]]
  let timer
  const body = new ReadableStream({ start(controller) {
    let i = 0
    const tick = () => { if (i === events.length) { controller.close(); return } const [event,data] = events[i++]; controller.enqueue(new TextEncoder().encode(`event: ${event}\r\ndata: ${JSON.stringify(data)}\r\n\r\n`)); timer = setTimeout(tick,180) }
    options.signal?.addEventListener('abort', () => { clearTimeout(timer); try { controller.error(new DOMException('Aborted','AbortError')) } catch { /* 이미 닫힌 스트림. */ } }, {once:true}); tick()
  }, cancel() { clearTimeout(timer) } })
  return new Response(body,{headers:{'Content-Type':'text/event-stream'}})
}
