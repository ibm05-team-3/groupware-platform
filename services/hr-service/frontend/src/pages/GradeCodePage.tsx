import { hrApi } from '../api/hrApi'
import type { Grade } from '../api/types'
import { checkCol, numberCol, textCol } from '../grid/columns'
import CodeGridPage from './CodeGridPage'

/** 직급코드: 직급코드·직급명·영문명·승진대상·사용·정렬순번·비고 */
export default function GradeCodePage() {
  return (
    <CodeGridPage<Grade>
      title="직급코드"
      path={['경영정보', '인사관리', '기초자료', '직급코드']}
      keywordLabel="직급코드/명"
      listTitle="직급코드 목록"
      load={hrApi.grades}
      save={hrApi.saveGrades}
      report="hr/GradeCode.rpt"
      newRow={(rows) => ({ useYn: true, promotionYn: false, sortOrder: rows.length })}
      columns={[
        textCol('code', '직급코드', { required: true, width: 110, align: 'center' }),
        textCol('name', '직급명', { required: true, width: 220 }),
        textCol('nameEn', '직급영문명', { width: 220 }),
        checkCol('promotionYn', '승진대상'),
        checkCol('useYn', '사용'),
        numberCol('sortOrder', '정렬순번', { width: 90, align: 'center' }),
        textCol('remark', '비고', { flex: 1 }),
      ]}
    />
  )
}
