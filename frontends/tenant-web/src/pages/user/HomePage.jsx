/**
 * @author 조휘재
 * 작성일: 2026-12-08
 */

import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router'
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
    q: '남은 연차 알려줘',
    a: '근태 관리의 내 연차에서 잔여 일수를 확인할 수 있어요.',
  },
  {
    q: '내 급여명세서 보여줘',
    a: '급여 관리의 내 급여명세서에서 이번 달 명세서를 열 수 있어요.',
  },
  {
    q: '결재 작성 화면 열어줘',
    a: '전자결재의 새 결재 작성 화면으로 바로 이동할 수 있어요.',
  },
]

const STEPS = [
  { no: '01', title: '계정과 회사', body: '회원가입 뒤 테넌트를 만듭니다. 회사마다 주소가 따로 있습니다.' },
  { no: '02', title: '구성원과 역할', body: '초대 메일을 보내고, 역할 배정에서 초안과 승인, 관리자를 나눕니다.' },
  { no: '03', title: '매일의 업무', body: '근태, 결재, 급여를 그 회사에서 처리합니다. 링키에게 명세서, 연차, 결재 문서를 물어볼 수 있습니다.' },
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
    a: '지금 하는 업무에 맞춰 답합니다. 급여는 명세서, 근태는 연차와 출퇴근, 결재는 작성 화면 이동과 양식, 신청 방법을 물어볼 수 있습니다.',
  },
  {
    id: 'tenants',
    q: '한 사람이 여러 회사에 속할 수 있나요?',
    a: '로그인 뒤 테넌트 선택에서 들어갈 회사를 고릅니다. 회사마다 주소가 따로 있습니다.',
  },
  {
    id: 'install',
    q: '설치가 필요한가요?',
    a: '웹 브라우저에서 사용합니다. 회사를 만든 뒤 초대 메일로 구성원을 들입니다.',
  },
  {
    id: 'roles',
    q: '권한은 어떻게 나뉘나요?',
    a: '멤버십의 역할 배정에서 관리자, 업무별 초안과 승인, 직원을 나눕니다.',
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
  if (id === 'linky') {
    return (
      <svg {...common}>
        <path d="M12 3.5l1.3 4.2h4.4l-3.5 2.6 1.3 4.2L12 12.2 8.5 14.5l1.3-4.2L6.3 7.7h4.4z" />
      </svg>
    )
  }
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

/** 제품 화면을 닮은 예시 보드. */
function HeroBoard() {
  const rows = [
    ['김하늘', '연차 신청', '대기'],
    ['이준서', '급여 명세서', '발행'],
    ['최서연', '출근', '09:02'],
  ]

  return (
    <figure>
      <div aria-hidden="true" className="overflow-hidden rounded-2xl border border-line bg-white shadow-[0_24px_50px_-28px_rgba(31,36,48,0.55)]">
        <div className="flex items-center gap-2 border-b border-line bg-white px-4 py-3">
          <span className="font-logo text-sm font-bold tracking-wide text-brand">GROUPWARE</span>
          <span className="ml-auto rounded-full bg-label px-2 py-0.5 text-[11px] font-medium text-tool">화면 예시</span>
        </div>
        <div className="grid sm:grid-cols-[132px_minmax(0,1fr)]">
          <div className="hidden border-r border-line bg-label p-2 sm:block">
            {['인사관리', '급여관리', '근태관리', '전자결재'].map((label, index) => (
              <p
                key={label}
                className={`rounded-lg px-2.5 py-2 text-[13px] ${index === 1 ? 'bg-white font-semibold text-brand' : 'text-ink'}`}
              >
                {label}
              </p>
            ))}
          </div>
          <div className="space-y-3 p-4">
            <p className="text-[13px] font-bold text-ink">오늘</p>
            <div className="grid grid-cols-3 gap-2">
              {[['결재 대기', '2건'], ['내 연차', '확인'], ['명세서', '12월']].map(([title, value]) => (
                <div key={title} className="rounded-lg border border-line bg-label px-2 py-2">
                  <p className="text-[11px] text-tool">{title}</p>
                  <p className="mt-1 text-[13px] font-semibold text-ink">{value}</p>
                </div>
              ))}
            </div>
            <div className="overflow-hidden rounded-lg border border-line">
              <div className="grid grid-cols-3 bg-label px-3 py-2 text-[11px] font-medium text-tool">
                <span>구성원</span>
                <span>내용</span>
                <span>상태</span>
              </div>
              {rows.map(([name, detail, state]) => (
                <div key={name} className="grid grid-cols-3 border-t border-line px-3 py-2 text-[12px] text-ink">
                  <span className="min-w-0 truncate">{name}</span>
                  <span className="min-w-0 truncate text-tool">{detail}</span>
                  <span className="min-w-0 truncate">{state}</span>
                </div>
              ))}
            </div>
            <div className="rounded-xl border border-line bg-white p-3">
              <p className="text-[12px] font-bold text-brand">링키</p>
              <p className="mt-2 ml-auto w-fit max-w-[90%] rounded-2xl rounded-tr-md bg-brand px-3 py-1.5 text-[12px] leading-5 text-white">남은 연차 알려줘</p>
              <p className="mt-2 w-fit max-w-[90%] rounded-2xl rounded-tl-md bg-label px-3 py-1.5 text-[12px] leading-5 text-ink">내 연차에서 잔여 일수를 확인할 수 있어요.</p>
            </div>
          </div>
        </div>
      </div>
      <figcaption className="sr-only">인사, 급여, 근태, 결재 예시</figcaption>
    </figure>
  )
}

/** 고른 기능의 작은 화면. */
function FeaturePreview({ id }) {
  if (id === 'payroll') {
    return (
      <MiniFrame title="급여 > 급여 명세서">
        <MiniTable
          headers={['지급월', '구분', '상태']}
          rows={[['2026-12', '정기', '발행'], ['2026-11', '정기', '발행']]}
        />
      </MiniFrame>
    )
  }
  if (id === 'attendance') {
    const days = ['월', '화', '수', '목', '금']
    return (
      <MiniFrame title="근태 > 내 근태 달력">
        <div className="grid grid-cols-5 gap-1.5">
          {days.map((day, index) => (
            <div
              key={day}
              className={`rounded-lg border px-1 py-2 text-center ${index === 2 ? 'border-brand bg-brand/10 text-brand' : 'border-line bg-white text-ink'}`}
            >
              <p className="text-[11px]">{day}</p>
              <p className="mt-1 text-[12px] font-semibold">{index === 2 ? '09:02' : '09:00'}</p>
            </div>
          ))}
        </div>
      </MiniFrame>
    )
  }
  if (id === 'approval') {
    return (
      <MiniFrame title="전자결재 > 결재함">
        <ul className="grid gap-2">
          {[['연차 신청', '대기'], ['경조 휴가', '진행'], ['근무 변경', '완료']].map(([title, state]) => (
            <li key={title} className="flex items-center justify-between rounded-lg border border-line px-3 py-2">
              <span className="text-[13px] text-ink">{title}</span>
              <span className={`rounded-full px-2 py-0.5 text-[11px] font-medium ${state === '대기' ? 'bg-orange-50 text-check' : 'bg-label text-tool'}`}>{state}</span>
            </li>
          ))}
        </ul>
      </MiniFrame>
    )
  }
  if (id === 'membership') {
    return (
      <MiniFrame title="멤버십 > 역할 배정">
        <ul className="grid gap-2">
          {[['김하늘', ['관리자', '직원']], ['이준서', ['급여-초안', '직원']]].map(([name, roles]) => (
            <li key={name} className="flex items-center justify-between gap-2 rounded-lg border border-line px-3 py-2">
              <span className="text-[13px] font-medium text-ink">{name}</span>
              <span className="flex gap-1">
                {roles.map((role) => (
                  <span key={role} className="rounded-full bg-brand/10 px-2 py-0.5 text-[11px] font-medium text-brand">{role}</span>
                ))}
              </span>
            </li>
          ))}
        </ul>
      </MiniFrame>
    )
  }
  return (
    <MiniFrame title="인사 > 직원 정보">
      <MiniTable
        headers={['이름', '부서', '직위']}
        rows={[['김하늘', '인사팀', '매니저'], ['이준서', '개발팀', '사원'], ['최서연', '경영팀', '사원']]}
      />
    </MiniFrame>
  )
}

/** 예시 화면의 창틀. */
function MiniFrame({ title, children }) {
  return (
    <div aria-hidden="true" className="overflow-hidden rounded-2xl border border-line bg-white">
      <div className="border-b border-line bg-label px-4 py-2.5 text-[12px] font-medium text-tool">{title}</div>
      <div className="p-4">{children}</div>
    </div>
  )
}

/** 예시 표. */
function MiniTable({ headers, rows }) {
  return (
    <div className="overflow-hidden rounded-lg border border-line text-[12px]">
      <div className="grid grid-cols-3 bg-label px-3 py-2 font-medium text-tool">
        {headers.map((header) => <span key={header} className="min-w-0 truncate">{header}</span>)}
      </div>
      {rows.map((row) => (
        <div key={row.join('-')} className="grid grid-cols-3 border-t border-line px-3 py-2 text-ink">
          {row.map((cell, index) => <span key={`${cell}-${index}`} className="min-w-0 truncate">{cell}</span>)}
        </div>
      ))}
    </div>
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
            링키는 급여, 근태, 결재에 대한 질문을 받습니다. 명세서, 남은 연차, 결재할 문서를 물어보세요.
          </p>
          <ul className="mt-6 grid gap-3 text-sm leading-6 text-white/85">
            <li>급여는 명세서와 실수령</li>
            <li>근태는 연차와 출퇴근 기록</li>
            <li>결재는 작성 화면과 신청 방법</li>
          </ul>
        </div>
        <div className="rounded-2xl bg-white p-4 text-ink shadow-lg sm:p-5">
          <div className="flex items-center justify-between">
            <p className="text-sm font-bold text-brand">링키</p>
            <p className="text-xs text-tool">대화 예시</p>
          </div>
          <div className="mt-4 grid gap-3">
            <p className="ml-auto w-fit max-w-[85%] rounded-2xl rounded-tr-md bg-brand px-3 py-2 text-sm leading-6 text-white">{sample.q}</p>
            <p className="w-fit max-w-[85%] rounded-2xl rounded-tl-md bg-label px-3 py-2 text-sm leading-6 text-ink">{sample.a}</p>
          </div>
          <div className="mt-4 flex flex-wrap gap-2" role="group" aria-label="예시 질문">
            {SAMPLES.map((item, itemIndex) => {
              const active = itemIndex === index
              return (
                <button
                  key={item.q}
                  type="button"
                  aria-pressed={active}
                  onClick={() => setIndex(itemIndex)}
                  className={`rounded-full border px-3 py-1.5 text-left text-[13px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand ${
                    active ? 'border-brand bg-brand/10 font-semibold text-brand' : 'border-line text-ink hover:bg-label'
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
              인사, 급여, 근태, 전자결재 서비스가 있는 그룹웨어 플랫폼입니다.
              링키는 오케스트레이터 에이전트로 자연어 질문을 알맞은 에이전트에 연결하고, "연차 신청 어디야?", "급여 명세서 보여줘"처럼 말하면 해당 메뉴나 화면으로 바로 이동하거나 데이터를 조회할 수 있습니다. 메뉴가 많고 구조가 깊어서 찾기 어려운 문제를 자연어 기반으로 해결하고, 필요하면 데이터 조회나 결재 문서 초안 작성까지 이어서 처리할 수 있습니다.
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
