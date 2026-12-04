import { hrApi } from '../api/hrApi'
import type { Job } from '../api/types'
import { checkCol, numberCol, textCol } from '../grid/columns'
import CodeGridPage from './CodeGridPage'

/** 직무코드: 직위코드 화면과 같은 구성 */
export default function JobCodePage() {
  return (
    <CodeGridPage<Job>
      title="직무코드"
      path={['경영정보', '인사관리', '기초자료', '직무코드']}
      keywordLabel="직무코드/명"
      listTitle="직무코드 목록"
      load={hrApi.jobs}
      save={hrApi.saveJobs}
      report="hr/JobCode.rpt"
      newRow={(rows) => ({ useYn: true, sortOrder: rows.length })}
      columns={[
        textCol('code', '직무코드', { required: true, width: 110, align: 'center' }),
        textCol('name', '직무명', { required: true, width: 230 }),
        textCol('nameEn', '직무영문명', { width: 230 }),
        checkCol('useYn', '사용'),
        numberCol('sortOrder', '정렬순번', { width: 90, align: 'center' }),
        textCol('remark', '비고', { flex: 1 }),
      ]}
    />
  )
}
