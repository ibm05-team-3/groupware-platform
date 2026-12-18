import { useEffect, useState } from 'react'
import { ApiError, showError } from '../api/client'
import { HR_API_BASE, hrApi } from '../api/hrApi'
import type { EmployeeDetail } from '../api/types'
import { Cell, Label, ReadOnly } from '../components/form'
import Icon from '../components/Icon'
import { PageHeader, SectionHeader } from '../components/ui'
import { GROUPS, useCommonCodes } from '../hooks/useCommonCodes'

const STATUS_LABEL = { ACTIVE: '근무', ON_LEAVE: '휴직', RESIGNED: '퇴직' } as const

/**
 * 내 인사정보 (직원 본인 조회, 읽기 전용).
 * 로그인 계정에 연결된 직원 1명만 서버가 토큰으로 찾는다 → 다른 직원 id 를 보낼 수 없다.
 * 수정은 인사 담당이 인사정보 화면에서 한다.
 */
export default function MyInfoPage() {
  const codes = useCommonCodes([GROUPS.EMPLOYMENT_TYPE, GROUPS.JOB_FAMILY, GROUPS.RECRUIT_TYPE, GROUPS.WORKPLACE, GROUPS.EDUCATION_LEVEL, GROUPS.WORK_STATUS])
  const [d, setD] = useState<EmployeeDetail | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [brokenPhoto, setBrokenPhoto] = useState(false)

  useEffect(() => {
    hrApi.myEmployee().then(setD).catch((e) => {
      // 계정에 연결된 직원이 없음(404)·로그인 안 됨(401)은 알림창 대신 화면에 안내
      if (e instanceof ApiError && (e.status === 404 || e.status === 401)) setNotice('로그인한 계정에 연결된 직원 정보가 없습니다. 인사 담당자에게 문의하세요.')
      else showError(e)
    })
  }, [])

  const status = (s: EmployeeDetail['status']) => {
    const name = codes.name(GROUPS.WORK_STATUS, s)
    return name !== s ? name : STATUS_LABEL[s]
  }

  return (
    <div>
      <PageHeader title="내 인사정보" path={['경영정보', '인사관리', '인사정보관리', '내 인사정보']} />
      {notice && <p className="mt-4 text-[13px] text-ink/60">{notice}</p>}
      {d && (
        <div className="flex gap-4">
          <div className="w-[150px] shrink-0">
            <SectionHeader title="사진" />
            <div className="flex h-44 items-center justify-center overflow-hidden rounded border-t border-ink/70 bg-slate-100 text-slate-300">
              {d.profileImageKey && !brokenPhoto ? (
                <img
                  src={`${HR_API_BASE}/employees/me/profile-image?v=${encodeURIComponent(d.profileImageKey)}`}
                  alt={`${d.name} 사진`}
                  className="h-full w-full object-cover"
                  onError={() => setBrokenPhoto(true)}
                />
              ) : (
                <Icon name="user" size={56} />
              )}
            </div>
          </div>

          <div className="min-w-0 flex-1">
            <SectionHeader title="재직정보" />
            <div className="grid grid-cols-[90px_1fr_90px_1fr_90px_1fr_90px_1fr] border-t border-ink/70">
              <Label>사번</Label>
              <Cell><ReadOnly value={d.empNo} /></Cell>
              <Label>성명</Label>
              <Cell><ReadOnly value={d.name} /></Cell>
              <Label>근무상태</Label>
              <Cell><ReadOnly value={status(d.status)} /></Cell>
              <Label>입사일자</Label>
              <Cell><ReadOnly value={d.hireDate} /></Cell>

              <Label>부서</Label>
              <Cell span={3}><ReadOnly value={d.departmentName} /></Cell>
              <Label>직위</Label>
              <Cell><ReadOnly value={d.positionName} /></Cell>
              <Label>직급</Label>
              <Cell><ReadOnly value={d.gradeName} /></Cell>

              <Label>직무</Label>
              <Cell><ReadOnly value={d.jobName} /></Cell>
              <Label>구분</Label>
              <Cell><ReadOnly value={codes.name(GROUPS.EMPLOYMENT_TYPE, d.employmentTypeCode)} /></Cell>
              <Label>직종</Label>
              <Cell><ReadOnly value={codes.name(GROUPS.JOB_FAMILY, d.jobFamilyCode)} /></Cell>
              <Label>사업장</Label>
              <Cell><ReadOnly value={codes.name(GROUPS.WORKPLACE, d.workplaceCode)} /></Cell>

              <Label>채용방법</Label>
              <Cell><ReadOnly value={codes.name(GROUPS.RECRUIT_TYPE, d.recruitTypeCode)} /></Cell>
              <Label>담당업무</Label>
              <Cell span={5}><ReadOnly value={d.duty} /></Cell>
            </div>

            <div className="mt-4">
              <SectionHeader title="인적사항" />
            </div>
            <div className="grid grid-cols-[90px_1fr_90px_1fr_90px_1fr_90px_1fr] border-t border-ink/70">
              <Label>성명(영문)</Label>
              <Cell><ReadOnly value={d.nameEn} /></Cell>
              <Label>성명(한자)</Label>
              <Cell><ReadOnly value={d.nameHanja} /></Cell>
              <Label>생년월일</Label>
              <Cell><ReadOnly value={d.birthDate && `${d.birthDate} (${d.calendarType === 'LUNAR' ? '음력' : '양력'})`} /></Cell>
              <Label>성별</Label>
              <Cell><ReadOnly value={d.gender === 'M' ? '남자' : d.gender === 'F' ? '여자' : ''} /></Cell>

              <Label>최종학력</Label>
              <Cell><ReadOnly value={codes.name(GROUPS.EDUCATION_LEVEL, d.educationLevelCode)} /></Cell>
              <Label>학과</Label>
              <Cell><ReadOnly value={d.schoolDept} /></Cell>
              <Label>전공</Label>
              <Cell><ReadOnly value={d.major} /></Cell>
              <Label>혼인여부</Label>
              <Cell><ReadOnly value={d.marriedYn === true ? '기혼' : d.marriedYn === false ? '미혼' : ''} /></Cell>

              <Label>휴대전화</Label>
              <Cell><ReadOnly value={d.mobile} /></Cell>
              <Label>비상연락처</Label>
              <Cell><ReadOnly value={d.emergencyPhone} /></Cell>
              <Label>사내번호</Label>
              <Cell><ReadOnly value={d.extensionNo} /></Cell>
              <Label>외국국적</Label>
              <Cell><ReadOnly value={d.nationality} /></Cell>

              <Label>E-mail</Label>
              <Cell span={3}><ReadOnly value={d.email} /></Cell>
              <Label>현주소</Label>
              <Cell span={3}><ReadOnly value={[d.zipCode && `(${d.zipCode})`, d.address, d.addressDetail].filter(Boolean).join(' ')} /></Cell>

              <Label>영문주소</Label>
              <Cell span={7}><ReadOnly value={d.addressEn} /></Cell>
            </div>
            <p className="mt-2 text-[11.5px] text-ink/50">정보 변경이 필요하면 인사 담당자에게 요청하세요.</p>
          </div>
        </div>
      )}
    </div>
  )
}
