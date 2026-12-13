/** 대시보드 목업 데이터 (시안 4). 필드명은 명세서 API 응답을 따른다. */
export const PERMS = ['hr:getMyEmployee', 'payroll:getDashboard', 'payroll:getMyPayslips', 'attendance:getDashboard']

export const MOCK = {
  clock: { clockInAt: '09:02', status: 'NORMAL', weekMinutes: 22 * 60 + 40 },
  leave: { remain: 8.5, granted: 15 },
  leavesToday: { count: 9, people: [{ name: '한지우', leaveType: '연차' }, { name: '정민호', leaveType: '연차' }, { name: '윤하늘', leaveType: '연차' }] },
  holidays: [{ date: '12/25 금', name: '성탄절', type: '공휴일' }, { date: '12/31 목', name: '연말 휴무', type: '회사 휴일' }, { date: '1/1 금', name: '신정', type: '공휴일' }],
  today: {
    headcount: 128, targetCount: 119, presentCount: 112, lateCount: 4, notInCount: 7, onLeaveCount: 9,
    departments: [['개발', 46, 39, 4, 3], ['영업', 28, 24, 2, 2], ['마케팅', 18, 16, 1, 1], ['경영지원', 20, 18, 1, 1], ['디자인', 16, 15, 1, 0]]
      .map(([name, total, present, onLeave, notIn]) => ({ name, total, present, onLeave, notIn })),
    checkIns: { hours: ['07', '08', '09', '10', '11', '12', '13', '14'], today: [2, 40, 95, 107, 110, 112, 112, 112], lastWeek: [1, 38, 92, 104, 107, 109, 109, 109] },
  },
  pending: [
    { title: '[지출] 11월 팀 워크숍 비용', drafterName: '박서연', submitted: '12/06', days: 3 },
    { title: '[휴가] 12/22~12/26 연차', drafterName: '정민호', submitted: '12/07', days: 2 },
    { title: '[구매] 개발용 노트북 5대', drafterName: '오지훈', submitted: '오늘', days: 0 },
  ],
  mine: [
    { title: '[출장] 부산 출장 정산', status: 'IN_PROGRESS', sub: '12/08 상신 · 1/2단계' },
    { title: '[휴가] 12/29 반차', status: 'REJECTED', sub: '12/07 반려' },
    { title: '[지출] 도서 구입비', status: 'APPROVED', sub: '12/05 승인' },
  ],
  payroll: { month: 12, currentRun: { status: '산정 중' }, todo: { unassigned: 2, missingInfo: 1 } },
  payslip: { title: '2026년 11월분', payDate: '11/25', isNew: true },
  activity: [
    ['09:02', '근태', '출근했습니다 (정상)'], ['어제 18:12', '근태', '퇴근했습니다 · 8시간 10분 근무'],
    ['어제 17:50', '결재', '[출장] 부산 출장 정산을 상신했습니다'], ['12/07 18:03', '결재', '[휴가] 12/29 반차 문서가 반려되었습니다'],
    ['12/05 16:40', '결재', '[지출] 도서 구입비 문서가 승인되었습니다'],
  ],
}
