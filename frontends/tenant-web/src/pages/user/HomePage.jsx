/**
 * @author 조휘재
 * 작성일: 2026-12-08
 */

import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { Icon } from '../../ai/icons.jsx'
import { MENU_SECTIONS } from '../../menuAccess'
import { useSession } from '../../session'
import { socialErrorText } from './socialError'

const FEATURES = [
  {
    id: 'hr',
    label: '인사관리',
    title: '조직과 구성원을 함께 관리합니다',
    body: '직원 정보가 회사의 기준입니다. 조직도, 발령, 코드를 인사관리에서 다룹니다.',
    points: [
      '직원 정보와 조직도를 함께 봅니다.',
      '부서, 직위, 직급, 직무 코드를 관리합니다.',
      '발령으로 조직의 변화를 남깁니다.',
    ],
  },
  {
    id: 'payroll',
    label: '급여관리',
    title: '정산부터 명세서까지',
    body: '급여를 실행하고 명세서를 만들며, 항목과 기준을 설정합니다.',
    points: [
      '급여 정산과 추가 급여를 실행합니다.',
      '급여 명세서와 내 급여명세서를 나눕니다.',
      '급여 항목, 급여 체계, 원천징수·4대보험 기준을 둡니다.',
    ],
  },
  {
    id: 'attendance',
    label: '근태관리',
    title: '출퇴근과 연차를 달력에서',
    body: '구성원은 자신의 근태와 연차를 보고, 관리자는 달력에서 기록을 맞춥니다.',
    points: [
      '내 근태 달력과 내 연차를 확인합니다.',
      '근태 달력에서 출퇴근을 보고 기록을 고칩니다.',
      '휴일 관리로 회사 휴일을 둡니다.',
    ],
  },
  {
    id: 'approval',
    label: '전자결재',
    title: '신청과 승인을 문서로',
    body: '올린 문서가 결재함에 도착하고, 결재선과 양식은 회사에 맞게 둡니다.',
    points: [
      '결재함에서 받은 문서를 처리합니다.',
      '새 결재 작성으로 신청을 올립니다.',
      '결재선 관리와 양식 관리로 흐름을 맞춥니다.',
    ],
  },
  {
    id: 'membership',
    label: '멤버십',
    title: '초대하고 역할을 나눕니다',
    body: '회사에 사람을 들이고, 누가 초안을 쓰고 누가 승인하는지 역할로 나눕니다.',
    points: [
      '초대 메일로 구성원을 들입니다.',
      '역할 배정에서 관리자, 초안, 승인을 나눕니다.',
      '테넌트 설정에서 회사 이름과 주소를 확인합니다.',
    ],
  },
]

const REASONS = [
  {
    id: 'shared',
    title: '이어진 기준',
    body: '직원 정보가 근태, 결재, 급여의 출발점입니다. 조직이 바뀌어도 그 정보를 기준으로 봅니다.',
  },
  {
    id: 'roles',
    title: '역할마다 다른 일',
    body: '직원, 초안, 승인, 관리자가 자기 역할의 일을 처리합니다.',
  },
  {
    id: 'linky',
    title: '업무를 아는 링키',
    body: '급여에서는 명세서, 근태에서는 연차, 결재에서는 작성 화면과 양식을 물어볼 수 있습니다.',
  },
  {
    id: 'web',
    title: '브라우저에서 시작',
    body: '웹에서 회사를 만들고, 초대 메일로 구성원을 들입니다.',
  },
]

const SAMPLES = [
  {
    q: '이번 주 금요일 연차 쓸래',
    a: '요청하신 대로 휴가 신청서 초안을 작성했습니다. 결재함 > 새 결재 작성 화면에서 내용을 확인하고 상신을 진행해 주세요.',
    rows: [
      ['제목', '연차 휴가 신청(12/18)'],
      ['휴가 유형', '연차'],
      ['시작일', '2026-12-18'],
      ['종료일', '2026-12-18'],
      ['일수', '1'],
      ['사유', '연차를 신청합니다.'],
    ],
  },
  {
    q: '급여명세서는 어디서 봐?',
    a: '급여 관리 > 급여 명세서에서 할 수 있어요.',
    shortcut: '급여 관리 > 급여 명세서',
  },
]

const STEPS = [
  { no: '01', title: '회원가입', body: '이메일로 확인 코드를 받은 뒤 비밀번호를 정합니다. 구글이나 네이버로 가입할 수도 있습니다.' },
  { no: '02', title: '테넌트 만들기', body: '소속이 없으면 테넌트를 만듭니다. 이름과 주소 이름을 입력합니다.' },
  { no: '03', title: '테넌트 선택', body: '회사를 고르면 그 회사 화면으로 들어갑니다.' },
]

const QUESTIONS = [
  {
    id: 'scope',
    q: '어떤 일을 할 수 있나요?',
    a: '인사관리, 급여관리, 근태관리, 전자결재, 구성원 초대와 역할 배정을 한 계정으로 사용합니다. 회사는 테넌트로 나뉩니다.',
  },
  {
    id: 'linky',
    q: '링키는 무엇을 도와주나요?',
    a: '인사 정보, 급여명세서, 출퇴근을 조회합니다. 결재는 작성 화면으로 안내합니다. 역할이 할 수 있는 일도 안내합니다. 휴가 신청서처럼 제목과 입력 초안은 채팅에서 만들고, 상신은 새 결재 작성 화면에서 합니다.',
  },
  {
    id: 'tenants',
    q: '한 사람이 여러 회사에 속할 수 있나요?',
    a: '로그인 뒤 테넌트 선택에서 들어갈 회사를 고릅니다. 회사마다 서브도메인 주소가 따로 있습니다.',
  },
  {
    id: 'install',
    q: '설치가 필요한가요?',
    a: '웹 브라우저에서 사용합니다. 회사를 만든 뒤 초대 메일로 구성원을 들입니다.',
  },
  {
    id: 'roles',
    q: '권한은 어떻게 나뉘나요?',
    a: '멤버십의 역할 배정에서 관리자, 인사·급여의 초안과 승인, 근태-관리, 결재-운영, 결재-열람, 직원을 나눕니다.',
  },
]

/** 선 아이콘. 장식이며 이름표는 옆 글자가 담당한다. */
function LineIcon({ id }) {
  const common = {
    viewBox: '0 0 24 24',
    'aria-hidden': true,
    className: 'h-5 w-5',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 1.6,
    strokeLinecap: 'round',
    strokeLinejoin: 'round',
  }

  if (id === 'hr' || id === 'shared') {
    return (
      <svg {...common}>
        <circle cx="9" cy="8" r="2.6" />
        <circle cx="16.5" cy="9" r="2" />
        <path d="M3.8 19.2c.5-2.8 2.6-4.2 5.2-4.2s4.7 1.4 5.2 4.2" />
        <path d="M14.2 15.2c1.3-.4 2.8.1 3.7 1.4.6.9.8 1.9.8 2.6" />
      </svg>
    )
  }
  if (id === 'payroll') {
    return (
      <svg {...common}>
        <rect x="4" y="3.5" width="16" height="17" rx="2" />
        <path d="M8 8h8M8 12h8M8 16h5" />
      </svg>
    )
  }
  if (id === 'attendance') {
    return (
      <svg {...common}>
        <circle cx="12" cy="12" r="8" />
        <path d="M12 8v4.5l3 2" />
      </svg>
    )
  }
  if (id === 'approval') {
    return (
      <svg {...common}>
        <rect x="4" y="3.5" width="16" height="17" rx="2" />
        <path d="M8 12.2l2.4 2.4L16.2 9" />
      </svg>
    )
  }
  if (id === 'membership' || id === 'roles') {
    return (
      <svg {...common}>
        <circle cx="12" cy="8" r="2.6" />
        <path d="M6.2 19c.6-2.8 2.8-4.2 5.8-4.2s5.2 1.4 5.8 4.2" />
        <path d="M18.2 4.8v3.2M16.6 6.4h3.2" />
      </svg>
    )
  }
  if (id === 'linky') return <Icon name="sparkle" className="h-5 w-5" />
  return (
    <svg {...common}>
      <rect x="3.5" y="4.5" width="17" height="12" rx="2" />
      <path d="M8 20h8M12 16.5V20" />
    </svg>
  )
}

/** 손님은 가입과 로그인, 회원은 테넌트 선택으로 보낸다. */
function StartActions({ session, tone = 'light' }) {
  const location = useLocation()
  const primary = tone === 'brand'
    ? 'inline-flex h-11 items-center rounded-lg bg-white px-5 text-sm font-semibold text-brand no-underline hover:bg-label focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white'
    : 'inline-flex h-11 items-center rounded-lg bg-brand px-5 text-sm font-semibold text-white no-underline hover:bg-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand'
  const secondary = tone === 'brand'
    ? 'inline-flex h-11 items-center rounded-lg border border-white/50 px-5 text-sm font-semibold text-white no-underline hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white'
    : 'inline-flex h-11 items-center rounded-lg border border-line bg-white px-5 text-sm font-semibold text-ink no-underline hover:bg-label focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand'

  if (session.status !== 'ready') {
    return <div className="h-11" aria-hidden="true" />
  }

  if (session.authenticated) {
    return (
      <Link to="/tenants" className={primary}>
        테넌트 선택하기
      </Link>
    )
  }

  return (
    <>
      <Link to="/signup" className={primary}>회원가입</Link>
      <Link
        to="/login"
        state={{ from: `${location.pathname}${location.search}` }}
        className={secondary}
      >
        로그인
      </Link>
    </>
  )
}

/** 테넌트 헤더와 왼쪽 메뉴를 줄인 예시 창. */
function SiteFrame({ activeMenu, sectionKey, activeItem, children, className = '' }) {
  return (
    <div aria-hidden="true" className={`overflow-hidden rounded-lg border border-line bg-white text-ink ${className}`}>
      <div className="flex items-center gap-1 border-b border-line bg-label px-2 py-1.5">
        <span className="font-logo shrink-0 text-[11px] font-bold tracking-wide text-brand">GROUPWARE</span>
        <nav className="flex min-w-0 flex-1 flex-wrap gap-0.5">
          {MENU_SECTIONS.map((section) => (
            <span
              key={section.key}
              className={`rounded px-1.5 py-0.5 text-[10px] font-medium whitespace-nowrap ${
                section.label === activeMenu ? 'bg-brand text-white' : 'text-ink'
              }`}
            >
              {section.label}
            </span>
          ))}
        </nav>
        <span className="inline-flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-brand text-[9px] font-semibold text-white">김</span>
      </div>
      <div className="flex items-stretch">
        {sectionKey ? <SiteMenu sectionKey={sectionKey} active={activeItem} /> : null}
        <div className="min-w-0 flex-1">{children}</div>
      </div>
    </div>
  )
}

/** 실제 왼쪽 메뉴와 같은 묶음·선택 색. */
function SiteMenu({ sectionKey, active }) {
  const section = MENU_SECTIONS.find((item) => item.key === sectionKey)
  if (!section) return null

  return (
    <aside className="w-[104px] shrink-0 border-r border-line bg-[#f7f9fc] py-1.5">
      {section.groups.map((group) => (
        <div key={group.label || group.items[0].label} className="mb-1">
          {group.label ? <p className="px-2 py-0.5 text-[9px] font-bold tracking-wide text-ink/45">{group.label}</p> : null}
          {group.items.map((item) => (
            <p
              key={item.label}
              className={`truncate px-3 py-0.5 text-[10px] leading-4 ${
                item.label === active ? 'bg-brand/10 font-bold text-brand' : 'text-ink/80'
              }`}
            >
              {item.label}
            </p>
          ))}
        </div>
      ))}
    </aside>
  )
}

/** 업무 화면의 제목과 경로. */
function ScreenTitle({ title, path, action }) {
  return (
    <div className="flex items-center gap-2 px-2.5 pt-2">
      <p className="shrink-0 text-[13px] font-extrabold tracking-tight">{title}</p>
      {action}
      {path ? <p className="ml-auto min-w-0 truncate text-[9px] text-ink/60">{path.join(' › ')}</p> : null}
    </div>
  )
}

/** 오늘의 업무. 대시보드의 할 일, 출퇴근, 연차, 명세서 배치를 따른다. */
function DashboardPreview() {
  return (
    <div className="space-y-2 p-2.5">
      <div>
        <p className="text-[13px] font-bold">오늘의 업무</p>
        <p className="text-[10px] text-tool">2026년 12월 14일 월요일</p>
      </div>
      <div className="grid grid-cols-2 divide-x divide-y divide-line overflow-hidden rounded border border-line sm:grid-cols-4 sm:divide-y-0">
        {[
          ['오늘 출근', '18 / 20명', '지각 1 · 미출근 1'],
          ['오늘 휴가', '2명', ''],
          ['재직 인원', '24명', ''],
          ['12월 급여 정산', '진행', '미배정 1명'],
        ].map(([label, value, sub]) => (
          <div key={label} className="px-2 py-1.5">
            <p className="truncate text-[9px] text-tool">{label}</p>
            <p className="text-[12px] font-bold">{value}</p>
            <p className="truncate text-[9px] text-tool">{sub || ' '}</p>
          </div>
        ))}
      </div>
      <div className="grid items-start gap-2 sm:grid-cols-[minmax(0,1.15fr)_minmax(0,0.85fr)]">
        <section className="rounded-lg border border-line p-2">
          <p className="text-[11px] font-semibold">내 할 일</p>
          <p className="mt-1.5 text-[9px] text-tool">결재할 문서 1건</p>
          <div className="flex items-center gap-1 border-t border-line py-1.5">
            <div className="min-w-0 flex-1">
              <p className="truncate text-[11px]">휴가 신청서</p>
              <p className="truncate text-[9px] text-tool">김하늘 기안 · 12-14 상신</p>
            </div>
            <span className="rounded border border-line px-1 py-0.5 text-[9px] text-tool">오늘</span>
            <span className="rounded bg-brand px-1.5 py-0.5 text-[9px] font-semibold text-white">결재하기</span>
          </div>
          <p className="text-[9px] text-tool">내가 올린 문서</p>
          <div className="flex items-center gap-1 border-t border-line py-1.5">
            <div className="min-w-0 flex-1">
              <p className="truncate text-[11px]">경조 휴가</p>
              <p className="truncate text-[9px] text-tool">진행중</p>
            </div>
            <span className="rounded border border-brand px-1.5 py-0.5 text-[9px] font-semibold text-brand">보기</span>
          </div>
          <p className="text-[9px] text-tool">급여</p>
          <div className="flex items-center gap-1 border-t border-line py-1.5">
            <div className="min-w-0 flex-1">
              <p className="truncate text-[11px]">2026-12 정기 급여 정산 · 진행</p>
              <p className="truncate text-[9px] text-tool">미배정 1명</p>
            </div>
            <span className="rounded border border-brand px-1.5 py-0.5 text-[9px] font-semibold text-brand">정산 열기</span>
          </div>
        </section>
        <div className="grid gap-2">
          <section className="rounded-lg border border-line p-2">
            <div className="flex items-center justify-between">
              <p className="text-[11px] font-semibold">출퇴근</p>
              <span className="rounded border border-brand px-1 py-0.5 text-[9px] text-brand">정상</span>
            </div>
            <p className="mt-1 text-[11px]"><b>근무 중</b> <span className="text-[9px] text-tool">09:02 출근</span></p>
            <p className="mt-1.5 rounded bg-brand py-1 text-center text-[10px] font-semibold text-white">퇴근하기</p>
            <p className="mt-1.5 text-[9px] text-tool">이번 주 누적 18시간 / 40시간</p>
            <div className="mt-1 h-1 rounded bg-label"><div className="h-full w-[45%] rounded bg-brand" /></div>
          </section>
          <section className="rounded-lg border border-line p-2">
            <div className="flex items-center justify-between">
              <p className="text-[11px] font-semibold">내 연차</p>
              <span className="text-[9px] text-brand">내역</span>
            </div>
            <p className="mt-1 text-[9px] text-tool">잔여 연차</p>
            <p className="text-[16px] font-bold leading-5">8<span className="ml-0.5 text-[10px] font-normal text-tool">일</span></p>
            <p className="text-[9px] text-tool">사용 4일 · 총 12일</p>
            <div className="my-1.5 h-1 rounded bg-label"><div className="h-full w-2/3 rounded bg-brand" /></div>
            <p className="rounded bg-brand py-1 text-center text-[10px] font-semibold text-white">연차 신청서 작성</p>
          </section>
          <section className="rounded-lg border border-line p-2">
            <p className="text-[11px] font-semibold">내 급여명세서</p>
            <div className="mt-1 flex items-center gap-1 border-t border-line pt-1.5">
              <div className="min-w-0 flex-1">
                <p className="truncate text-[11px]">2026년 12월 급여명세서</p>
                <p className="text-[9px] text-tool">12-25 지급</p>
              </div>
              <span className="rounded border border-red-500 px-1 py-0.5 text-[9px] text-red-600">미열람</span>
              <span className="rounded border border-brand px-1.5 py-0.5 text-[9px] font-semibold text-brand">열람</span>
            </div>
          </section>
        </div>
      </div>
    </div>
  )
}

/** 오늘의 업무 예시. */
function HeroBoard() {
  return (
    <figure>
      <SiteFrame className="shadow-[0_24px_50px_-28px_rgba(31,36,48,0.55)]">
        <DashboardPreview />
      </SiteFrame>
      <figcaption className="sr-only">오늘의 업무 화면 예시. 결재할 문서, 출퇴근, 잔여 연차, 급여명세서</figcaption>
    </figure>
  )
}

/** 고른 기능의 작은 화면. 헤더·왼쪽 메뉴·본문 배치는 업무 화면과 같다. */
function FeaturePreview({ id }) {
  if (id === 'payroll') return <PayrollPreview />
  if (id === 'attendance') return <AttendancePreview />
  if (id === 'approval') return <ApprovalPreview />
  if (id === 'membership') return <MembershipPreview />
  return <HrPreview />
}

function HrPreview() {
  const rows = [
    ['1', '000103', '박도윤', '인사팀'],
    ['2', '000104', '최지우', '인사팀'],
    ['3', '000105', '정하준', '재무팀'],
  ]
  return (
    <SiteFrame activeMenu="인사관리" sectionKey="hr" activeItem="인사정보">
      <ScreenTitle title="인사정보" path={['인사관리', '인사정보관리', '인사정보']} />
      <div className="m-2.5 overflow-hidden rounded border border-line text-[10px]">
        <table className="w-full border-collapse">
          <thead>
            <tr className="bg-[#f3f5f9] font-semibold text-tool">
              <th className="w-10 px-2 py-1 text-center">순번</th>
              <th className="w-16 px-2 py-1 text-center">사번</th>
              <th className="w-14 px-2 py-1 text-center">성명</th>
              <th className="px-2 py-1 text-left">부서</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row[1]} className="border-t border-line">
                <td className="px-2 py-1 text-center">{row[0]}</td>
                <td className="px-2 py-1 text-center">{row[1]}</td>
                <td className="px-2 py-1 text-center">{row[2]}</td>
                <td className="px-2 py-1">{row[3]}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </SiteFrame>
  )
}

function PayrollPreview() {
  const rows = [
    ['이준서', '개발팀', '3,240,000', '미발송', 'bg-label text-tool'],
    ['김하늘', '인사팀', '2,980,000', '열람', 'bg-emerald-50 text-emerald-700'],
  ]
  return (
    <SiteFrame activeMenu="급여관리" sectionKey="payroll" activeItem="급여 명세서">
      <ScreenTitle title="급여 명세서" path={['급여', '급여 명세서']} />
      <div className="m-2.5 overflow-hidden rounded border border-line text-[10px]">
        <div className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto_auto] bg-[#f3f5f9] px-2 py-1 font-semibold text-tool">
          <span>이름</span><span>부서</span><span className="px-2 text-right">실지급</span><span>상태</span>
        </div>
        {rows.map(([name, team, pay, status, tone]) => (
          <div key={name} className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto_auto] items-center border-t border-line px-2 py-1">
            <span className="truncate">{name}</span>
            <span className="truncate">{team}</span>
            <span className="px-2 text-right tabular-nums">{pay}</span>
            <span className={`rounded-full px-1.5 py-0.5 text-[9px] font-medium ${tone}`}>{status}</span>
          </div>
        ))}
      </div>
    </SiteFrame>
  )
}

function AttendancePreview() {
  const days = [
    ['14', '정상', 'bg-emerald-100 text-emerald-700', '09:00~18:00'],
    ['15', '지각', 'bg-amber-100 text-amber-700', '09:18~18:00'],
    ['16', '휴가', 'bg-sky-100 text-sky-700', '연차'],
    ['17', '휴일', 'bg-slate-200 text-slate-700', '공휴일'],
  ]
  return (
    <SiteFrame activeMenu="근태관리" sectionKey="attendance" activeItem="내 근태 달력">
      <div className="px-2.5 pt-2">
        <p className="text-[13px] font-bold">내 근태</p>
        <p className="text-[9px] text-tool">오늘 출퇴근을 등록하고, 한 달 기록을 확인합니다.</p>
      </div>
      <div className="mx-2.5 mt-2 flex flex-wrap items-center gap-1.5 rounded border border-line px-2 py-1.5 text-[10px]">
        <b>오늘</b>
        <span>출근 <b>09:02</b></span>
        <span>퇴근 <b>-</b></span>
        <span className="rounded bg-emerald-100 px-1 py-0.5 text-[9px] text-emerald-700">정상</span>
        <span className="ml-auto rounded bg-brand px-2 py-0.5 text-[9px] text-white">퇴근</span>
      </div>
      <div className="m-2.5 grid grid-cols-4 gap-1">
        {days.map(([date, status, tone, time]) => (
          <div key={date} className="rounded border border-line p-1">
            <p className="text-[10px] font-semibold">{date}</p>
            <p className={`mt-0.5 w-fit rounded px-1 text-[9px] ${tone}`}>{status}</p>
            <p className="mt-0.5 truncate text-[8px] text-tool">{time}</p>
          </div>
        ))}
      </div>
    </SiteFrame>
  )
}

function ApprovalPreview() {
  return (
    <SiteFrame activeMenu="전자결재" sectionKey="approvals" activeItem="새 결재 작성">
      <div className="px-2.5 pt-2">
        <p className="text-[13px] font-semibold">새 결재 작성</p>
        <p className="text-[9px] text-tool">양식을 고르고 입력 항목과 결재선을 지정합니다.</p>
      </div>
      <div className="m-2.5 grid gap-1.5 rounded border border-brand/30 bg-brand/5 p-2">
        <p className="text-[10px] font-semibold">AI 기안 도우미</p>
        <p className="rounded border border-line bg-white px-2 py-1.5 text-[10px] leading-4 text-tool">예: 이번 주 금요일이랑 다음 주 월요일 연차 쓸래, 가족 행사야</p>
        <p className="text-[9px] leading-4 text-tool">선택한 「휴가 신청서」 양식에 맞춰 입력란을 채워요. 상신 전에 직접 확인하세요.</p>
        <p className="w-fit rounded bg-brand px-2 py-1 text-[9px] font-semibold text-white">AI로 작성</p>
      </div>
      <div className="mx-2.5 mb-2.5 grid gap-1 text-[10px]">
        <p className="font-semibold">결재 양식 *</p>
        <p className="rounded border border-line px-2 py-1">휴가 신청서 (VAC)</p>
        <p className="font-semibold">제목 *</p>
        <p className="rounded border border-line px-2 py-1 text-tool">결재 문서 제목을 입력하세요</p>
      </div>
    </SiteFrame>
  )
}

function MembershipPreview() {
  const rows = [
    ['kim@company.com', '김하늘', '관리자 · 결재-운영'],
    ['lee@company.com', '이준서', '급여-초안 · 직원'],
    ['choi@company.com', '최서연', '근태-관리 · 결재-열람'],
  ]
  return (
    <SiteFrame activeMenu="멤버십" sectionKey="membership" activeItem="역할 배정">
      <ScreenTitle title="역할 배정" path={['멤버십', '역할 배정']} action={<span className="rounded-[3px] bg-brand px-1.5 py-0.5 text-[9px] font-semibold text-white">조회</span>} />
      <div className="mx-2.5 mt-2 flex border-y border-t-ink/70 border-b-line text-[10px]">
        <span className="flex w-10 items-center justify-center border-r border-line bg-label font-bold">검색</span>
        <span className="px-2 py-1 text-tool">가입자id 또는 직원 이름</span>
      </div>
      <div className="mx-2.5 mt-2 flex items-end">
        <p className="text-[12px] font-extrabold">가입자 목록</p>
        <span className="ml-1 rounded-full bg-orange-50 px-1.5 text-[9px] font-bold text-orange-500">3건</span>
      </div>
      <div className="mx-2.5 mt-1 mb-2.5 overflow-hidden rounded border border-line text-[10px]">
        <div className="grid grid-cols-[minmax(0,1.2fr)_auto_minmax(0,1fr)] bg-[#f3f5f9] px-1.5 py-1 text-center font-semibold text-tool">
          <span>가입자id</span><span>직원</span><span>역할</span>
        </div>
        {rows.map(([email, name, roles]) => (
          <div key={email} className="grid grid-cols-[minmax(0,1.2fr)_auto_minmax(0,1fr)] items-center border-t border-line px-1.5 py-1">
            <span className="truncate">{email}</span>
            <span className="px-1">{name}</span>
            <span className="truncate text-brand">{roles}</span>
          </div>
        ))}
      </div>
    </SiteFrame>
  )
}

/** 기능 탭과 설명. */
function FeatureSection() {
  const [selected, setSelected] = useState(FEATURES[0].id)
  const feature = FEATURES.find((item) => item.id === selected) ?? FEATURES[0]

  return (
    <section id="features" className="scroll-mt-6 bg-label px-4 py-16 sm:px-8 sm:py-24 md:px-12">
      <div className="mx-auto max-w-6xl">
        <h2 className="text-2xl font-extrabold text-ink sm:text-3xl">필요한 업무를 골라 보세요</h2>
        <p className="mt-3 max-w-2xl text-base leading-7 text-tool">인사, 급여, 근태, 결재, 멤버십을 회사 단위로 제공합니다.</p>
        <div role="tablist" aria-label="기능" className="mt-8 grid grid-cols-2 gap-2 sm:grid-cols-5">
          {FEATURES.map((item) => {
            const active = item.id === feature.id
            return (
              <button
                key={item.id}
                type="button"
                role="tab"
                id={`feature-tab-${item.id}`}
                aria-selected={active}
                aria-controls="feature-panel"
                onClick={() => setSelected(item.id)}
                className={`flex flex-col items-center justify-center gap-1 rounded-xl border px-2 py-3 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand ${
                  active ? 'border-brand bg-white text-brand' : 'border-line bg-white text-ink hover:border-brand/40'
                }`}
              >
                <LineIcon id={item.id} />
                {item.label}
              </button>
            )
          })}
        </div>
        <div
          role="tabpanel"
          id="feature-panel"
          aria-labelledby={`feature-tab-${feature.id}`}
          className="mt-4 grid items-center gap-8 rounded-2xl border border-line bg-white p-5 sm:p-8 lg:grid-cols-2"
        >
          <div>
            <h3 className="text-xl font-extrabold text-ink sm:text-2xl">{feature.title}</h3>
            <p className="mt-3 text-base leading-7 text-tool">{feature.body}</p>
            <ul className="mt-5 grid gap-2">
              {feature.points.map((point) => (
                <li key={point} className="flex gap-2 text-sm leading-6 text-ink">
                  <span aria-hidden="true" className="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-brand" />
                  {point}
                </li>
              ))}
            </ul>
          </div>
          <FeaturePreview id={feature.id} />
        </div>
      </div>
    </section>
  )
}

/** 링키 예시 대화. 질문을 누르면 답이 바뀐다. */
function LinkySection() {
  const [index, setIndex] = useState(0)
  const sample = SAMPLES[index]

  return (
    <section id="linky" className="scroll-mt-6 bg-ink px-4 py-16 text-white sm:px-8 sm:py-24 md:px-12">
      <div className="mx-auto grid max-w-6xl items-center gap-10 lg:grid-cols-2">
        <div>
          <p className="text-sm font-semibold text-check">AI 링키</p>
          <h2 className="mt-3 text-2xl font-extrabold sm:text-3xl">지금 하는 일에 답합니다</h2>
          <p className="mt-4 text-base leading-7 text-white/75">
            링키는 인사, 급여, 근태, 결재와 역할에 답합니다. 명세서 위치와 휴가 신청서 초안을 물어보세요.
          </p>
          <ul className="mt-6 grid gap-3 text-sm leading-6 text-white/85">
            <li>인사는 직원 정보</li>
            <li>급여는 명세서와 실수령</li>
            <li>근태는 출퇴근 기록</li>
            <li>결재는 작성 화면으로 이동</li>
            <li>역할은 누가 무엇을 할 수 있는지</li>
          </ul>
        </div>
        <div className="rounded-2xl bg-white p-4 text-ink shadow-lg sm:p-5">
          <div className="flex items-center gap-2">
            <span className="text-brand">
              <Icon name="sparkle" className="h-5 w-5" />
            </span>
            <p className="mr-auto text-base font-semibold">링키</p>
            <p className="text-xs text-tool">대화 예시</p>
          </div>
          <div className="mt-4 grid gap-3">
            <p className="ml-auto w-fit max-w-[85%] rounded-2xl rounded-tr-md bg-label px-3 py-2 text-sm leading-6">{sample.q}</p>
            <div className="flex gap-2">
              <span className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-brand/5 text-brand">
                <Icon name="sparkle" />
              </span>
              <div className="min-w-0">
                <p className="text-sm leading-6">{sample.a}</p>
                {sample.rows && (
                  <div className="mt-3 overflow-hidden rounded-xl border border-line">
                    <table className="w-full border-collapse text-left text-xs">
                      <thead className="bg-label">
                        <tr>
                          <th className="border-b border-line px-2 py-1.5 font-medium whitespace-nowrap">항목</th>
                          <th className="border-b border-line px-2 py-1.5 font-medium">내용</th>
                        </tr>
                      </thead>
                      <tbody>
                        {sample.rows.map(([label, value]) => (
                          <tr key={label} className="border-b border-line last:border-0">
                            <td className="whitespace-nowrap px-2 py-1.5">{label}</td>
                            <td className="px-2 py-1.5">{value}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
                {sample.shortcut && (
                  <p className="mt-3 flex w-fit max-w-full items-center gap-2 rounded-full border border-line px-3 py-1.5 text-sm text-brand">
                    {sample.shortcut} 화면으로
                    <Icon name="arrow" className="h-4 w-4 shrink-0" />
                  </p>
                )}
                <div className="mt-1 flex items-center text-tool" aria-hidden="true">
                  <span title="좋아요" className="flex h-8 w-8 items-center justify-center"><Icon name="like" /></span>
                  <span title="싫어요" className="flex h-8 w-8 items-center justify-center"><Icon name="dislike" /></span>
                  <span title="답변 복사" className="flex h-8 w-8 items-center justify-center"><Icon name="copy" /></span>
                </div>
              </div>
            </div>
          </div>
          <div className="mt-4 rounded-3xl border border-line px-3 py-2 shadow-sm">
            <p className="text-sm text-tool">링키에게 물어보세요</p>
            <div className="mt-2 flex justify-end">
              <span aria-hidden="true" className="flex h-8 w-8 items-center justify-center rounded-full bg-brand text-sm text-white">↑</span>
            </div>
          </div>
          <div className="mt-3 flex flex-wrap gap-2" role="group" aria-label="예시 질문">
            {SAMPLES.map((item, itemIndex) => {
              const active = itemIndex === index
              return (
                <button
                  key={item.q}
                  type="button"
                  aria-pressed={active}
                  onClick={() => setIndex(itemIndex)}
                  className={`rounded-full border px-3 py-1.5 text-left text-[13px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand ${
                    active ? 'border-brand bg-brand/10 font-semibold text-brand' : 'border-line text-brand hover:bg-brand/5'
                  }`}
                >
                  {item.q}
                </button>
              )
            })}
          </div>
        </div>
      </div>
    </section>
  )
}

/** 자주 묻는 질문. 하나만 펼친다. */
function FaqSection() {
  const [openId, setOpenId] = useState(QUESTIONS[0].id)

  return (
    <section id="faq" className="scroll-mt-6 bg-label px-4 py-16 sm:px-8 sm:py-24 md:px-12">
      <div className="mx-auto max-w-3xl">
        <h2 className="text-2xl font-extrabold text-ink sm:text-3xl">자주 묻는 질문</h2>
        <div className="mt-8 divide-y divide-line overflow-hidden rounded-2xl border border-line bg-white">
          {QUESTIONS.map((item) => {
            const open = openId === item.id
            const panelId = `faq-${item.id}`
            return (
              <div key={item.id}>
                <h3>
                  <button
                    type="button"
                    aria-expanded={open}
                    aria-controls={panelId}
                    onClick={() => setOpenId(open ? '' : item.id)}
                    className="flex w-full items-center justify-between gap-4 px-5 py-4 text-left text-base font-semibold text-ink hover:bg-label focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-brand"
                  >
                    {item.q}
                    <svg
                      viewBox="0 0 16 16"
                      aria-hidden="true"
                      className={`h-4 w-4 shrink-0 text-tool transition-transform motion-reduce:transition-none ${open ? 'rotate-180' : ''}`}
                    >
                      <path d="M3.5 6.2 8 10.5l4.5-4.3" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
                    </svg>
                  </button>
                </h3>
                <div id={panelId} role="region" hidden={!open} className="px-5 pb-4 text-sm leading-6 text-tool">
                  {item.a}
                </div>
              </div>
            )
          })}
        </div>
      </div>
    </section>
  )
}

/** 비로그인 홈과 계정 홈의 소개. */
function Landing() {
  const session = useSession()
  const signedIn = session.status === 'ready' && session.authenticated

  return (
    <div>
      <section className="bg-label px-4 pt-8 pb-16 sm:px-8 sm:pt-14 sm:pb-24 md:px-12">
        <div className="mx-auto grid max-w-6xl items-center gap-12 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.05fr)]">
          <div>
            <p className="text-sm font-semibold text-brand">인사 · 급여 · 근태 · 결재</p>
            <h1 className="mt-3 text-3xl font-extrabold leading-snug text-ink sm:text-5xl sm:leading-tight">
              AI 인사·급여
              <br />
              그룹웨어
              <br />
              SaaS 플랫폼
            </h1>
            <p className="mt-5 max-w-xl text-base leading-7 text-tool sm:text-lg">
              회사 단위로 인사, 급여, 근태, 전자결재를 씁니다. 링키에게 급여명세서, 결재 작성을 말하면 해당 화면으로 안내하거나 조회 결과를 보여 줍니다. 휴가 신청서는 채팅에서 초안을 만들고, 상신은 작성 화면에서 합니다.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <StartActions session={session} />
            </div>
            {session.status === 'ready' && (
              <p className="mt-4 text-sm text-tool">
                {signedIn ? '들어가실 회사를 선택합니다.' : '회원가입 후 회사를 만들 수 있습니다.'}
              </p>
            )}
          </div>
          <HeroBoard />
        </div>
      </section>

      <section className="bg-white px-4 py-16 sm:px-8 sm:py-24 md:px-12">
        <div className="mx-auto max-w-6xl">
          <h2 className="text-2xl font-extrabold text-ink sm:text-3xl">직원 정보가 일의 기준이 됩니다</h2>
          <p className="mt-3 max-w-2xl text-base leading-7 text-tool">
            담당자와 구성원이 그 기준으로 각자 역할의 일과 질문을 처리합니다.
          </p>
          <ul className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {REASONS.map((item) => (
              <li key={item.id} className="rounded-2xl border border-line p-5">
                <span className="inline-flex h-10 w-10 items-center justify-center rounded-xl bg-brand/10 text-brand">
                  <LineIcon id={item.id} />
                </span>
                <h3 className="mt-4 text-base font-extrabold text-ink">{item.title}</h3>
                <p className="mt-2 text-sm leading-6 text-tool">{item.body}</p>
              </li>
            ))}
          </ul>
        </div>
      </section>

      <FeatureSection />
      <LinkySection />

      <section id="start" className="scroll-mt-6 bg-white px-4 py-16 sm:px-8 sm:py-24 md:px-12">
        <div className="mx-auto max-w-6xl">
          <h2 className="text-2xl font-extrabold text-ink sm:text-3xl">시작은 세 단계입니다</h2>
          <ol className="mt-10 grid gap-4 lg:grid-cols-3">
            {STEPS.map((step) => (
              <li key={step.no} className="rounded-2xl border border-line p-6">
                <p className="font-logo text-sm font-bold text-brand">{step.no}</p>
                <h3 className="mt-3 text-lg font-extrabold text-ink">{step.title}</h3>
                <p className="mt-2 text-sm leading-6 text-tool">{step.body}</p>
              </li>
            ))}
          </ol>
        </div>
      </section>

      <FaqSection />

      <section className="bg-brand px-4 py-16 text-white sm:px-8 sm:py-20 md:px-12">
        <div className="mx-auto max-w-6xl">
          <h2 className="text-2xl font-extrabold sm:text-3xl">
            {signedIn ? '회사로 들어가 보세요' : '첫 회사를 열어 보세요'}
          </h2>
          <p className="mt-3 max-w-xl text-base leading-7 text-white/80">
            {signedIn
              ? '테넌트를 고르면 인사, 급여, 근태, 결재를 사용할 수 있습니다.'
              : '계정을 만들고 구성원을 초대하면, 그 회사에서 인사와 급여를 시작할 수 있습니다.'}
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <StartActions session={session} tone="brand" />
          </div>
        </div>
      </section>
    </div>
  )
}

/** 랜딩 페이지. 소셜 로그인 실패 문장이 있으면 본문 위에 보여 준다. */
function HomePage() {
  const socialError = socialErrorText(window.location.search)

  useEffect(() => {
    document.title = 'GROUPWARE'
  }, [])

  return (
    <>
      {socialError ? (
        <p role="alert" className="border-b border-line bg-orange-50 px-4 py-3 text-sm whitespace-pre-wrap text-ink sm:px-8 md:px-12">
          {socialError}
        </p>
      ) : null}
      <Landing />
    </>
  )
}

export default HomePage
