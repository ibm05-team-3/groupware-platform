import { hrApi } from '../api/hrApi'
import type { Position } from '../api/types'
import { checkCol, numberCol, textCol } from '../grid/columns'
import CodeGridPage from './CodeGridPage'

/** 직위코드: 직위코드·직위명·직위영문명·사용·정렬순번·비고 */
export default function PositionCodePage() {
  return (
    <CodeGridPage<Position>
      title="직위코드"
      path={['경영정보', '인사관리', '기초자료', '직위코드']}
      keywordLabel="직위코드/명"
      listTitle="직위코드 목록"
      load={hrApi.positions}
      save={hrApi.savePositions}
      report="hr/PositionCode.rpt"
      newRow={(rows) => ({ useYn: true, sortOrder: rows.length })}
      columns={[
        textCol('code', '직위코드', { required: true, width: 110, align: 'center' }),
        textCol('name', '직위명', { required: true, width: 230 }),
        textCol('nameEn', '직위영문명', { width: 230 }),
        checkCol('useYn', '사용'),
        numberCol('sortOrder', '정렬순번', { width: 90, align: 'center' }),
        textCol('remark', '비고', { flex: 1 }),
      ]}
    />
  )
}
