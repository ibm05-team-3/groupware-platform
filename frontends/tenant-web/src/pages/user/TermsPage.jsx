/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

import { useEffect } from 'react'

const ko = {
  title: '이용약관',
  lead: 'GROUPWARE는 팀 프로젝트로 만든 서비스입니다. 이 약관은 서비스를 쓰는 동안의 약속입니다.',
  sections: [
    {
      heading: '1. 서비스',
      body: '회원가입, 테넌트, 인사, 급여, 근태, 결재, 링키 대화, 메신저를 시험하는 용도입니다. 영업이나 상시 운영을 약속하지 않습니다.',
      items: [
        '링키 대화를 처리할 때 질문과 관련 내용이 Google에 전달될 수 있습니다.',
      ],
    },
    {
      heading: '2. 중단',
      items: [
        '예고 없이 서비스를 멈추거나 사이트를 없앨 수 있습니다.',
        '그때 계정, 테넌트, 인사, 급여, 근태, 결재, 링키 대화, 메신저 기록이 함께 사라질 수 있습니다.',
        '개인정보처리방침에 적힌 보관 기간은 서비스가 운영되는 동안에만 적용됩니다.',
        '중요한 기록의 유일한 보관 장소로 쓰지 않습니다.',
      ],
    },
    {
      heading: '3. 이용',
      items: [
        '이 사이트를 쓰면 이 약관에 동의한 것으로 봅니다.',
        '넣은 내용에 대한 책임은 넣은 사람에게 있습니다.',
      ],
    },
    {
      heading: '4. 계정과 테넌트',
      items: [
        '이메일로 가입한 회원은 자신의 이메일과 비밀번호를 관리합니다. Google이나 네이버로만 연결된 계정은 비밀번호가 없을 수 있습니다. 로그인 화면에서 그 계정을 처음 연결하면 이메일은 저장하지 않습니다.',
        '테넌트를 만든 사람은 그 테넌트의 입장을 멈출 수 있습니다. 멈추면 그 테넌트로는 들어가지 못합니다. 사람 계정과 인사, 급여, 근태, 결재 기록은 남고, 테넌트 이름과 주소 이름도 남습니다. 아직 수락하지 않은 초대 이메일은 지웁니다.',
        '회원은 계정 설정에서 탈퇴할 수 있습니다. 탈퇴하면 이메일, 비밀번호, 화면에 보이던 이름, Google 또는 네이버 연결을 지우고 로그아웃합니다. 그 계정으로는 다시 로그인할 수 없습니다. 누구였는지 알 수 없게 비운 회원 기록과, 어느 테넌트에 속해 있었는지는 남습니다.',
        '서비스가 사라지면 그 계정도 함께 사라질 수 있습니다.',
      ],
    },
    {
      heading: '5. 책임',
      body: '오류, 중단, 데이터 손실이 생겨도 이 팀 프로젝트는 배상하지 않습니다.',
    },
    {
      heading: '6. 약관의 변경',
      body: '약관은 바뀔 수 있습니다. 바꾼 내용은 이 화면에 올립니다. 바꾼 뒤에도 서비스를 쓰면 바꾼 약관에 동의한 것으로 봅니다.',
    },
  ],
}

/** 팀 프로젝트의 이용 조건. 운영 중단과 사이트 소멸을 적는다. */
function TermsPage() {
  useEffect(() => {
    document.title = ko.title
  }, [])

  return (
    <article className="px-4 py-6 sm:px-8 sm:py-8 md:px-12 md:py-10">
      <div className="mx-auto max-w-3xl">
        <h1 className="text-2xl font-semibold text-brand sm:text-3xl">{ko.title}</h1>
        <p className="mt-4 text-sm leading-6 text-tool">{ko.lead}</p>
        {ko.sections.map((section) => (
          <section key={section.heading}>
            <h2 className="mt-8 text-lg font-semibold text-brand">{section.heading}</h2>
            {section.body && <p className="mt-3 text-sm leading-6 text-tool">{section.body}</p>}
            {section.items && (
              <ul className="mt-3 list-disc space-y-1 pl-5 text-sm leading-6 text-tool">
                {section.items.map((item) => (
                  <li key={item}>{item}</li>
                ))}
              </ul>
            )}
          </section>
        ))}
      </div>
    </article>
  )
}

export default TermsPage
