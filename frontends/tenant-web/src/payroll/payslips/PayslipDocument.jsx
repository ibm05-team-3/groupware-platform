
import { Button } from '../components/Controls'
import { number, quantity, won } from '../format'
import { runKind } from './payslipFormat'
import './payslip.css'

const th = 'border border-line bg-label p-2 text-left font-medium'
const td = 'border border-line p-2'

/** [지급·공제 표] 발급된 항목과 API가 저장한 합계를 표시한다. */
function AmountTable({ title, items, total }) {
  return <table className="w-full table-fixed border-collapse">
    <caption className="pb-1.5 text-left font-bold text-brand">{title}</caption>
    <thead className="sr-only"><tr><th scope="col">항목</th><th scope="col">금액</th></tr></thead>
    <tbody>
      {items.map(({ name, amount }, index) => <tr key={index}>
        <th scope="row" className={th + ' w-1/2 break-words'}>{name}</th>
        <td className={td + ' text-right tabular-nums'}>{number(amount)}</td>
      </tr>)}
    </tbody>
    <tfoot><tr><th scope="row" className={th}>{title} 합계</th><td className={td + ' text-right font-bold tabular-nums'}>{number(total)}</td></tr></tfoot>
  </table>
}

/** [명세서 문서] 6-3 또는 6-7 스냅샷으로 같은 문서를 그린다. 직원 인쇄는 이 문서만 출력한다. */
export default function PayslipDocument({ document: slip, compact = false, printable = false }) {
  const [year, month] = slip.payMonth.split('-')
  const employee = slip.employee ?? {}
  const attendance = slip.attendance ?? {}
  const details = [
    ['성명', employee.name], ['사번', employee.empNo],
    ['부서', employee.departmentName], ['직급', employee.gradeName],
    ['지급일', slip.payDate], ['정산 기간', [slip.periodFrom, slip.periodTo].filter(Boolean).join(' ~ ')],
  ]
  return <article aria-label="급여명세서 문서"
    className={'space-y-3 border border-line bg-white ' + (compact ? 'p-4' : 'mx-auto w-full max-w-4xl p-5') + (printable ? ' payslip-print' : '')}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className={(compact ? 'text-base' : 'text-xl') + ' font-bold'}>
        {year}년 {Number(month)}월 {slip.runType === 'EXTRA' ? runKind(slip) + ' ' : ''}급여명세서
      </h2>
      {printable && <div className="no-print"><Button onClick={() => window.print()}>인쇄</Button></div>}
    </div>
    <dl className="grid grid-cols-1 border-t border-l border-line sm:grid-cols-2">
      {details.map(([label, value]) => <div key={label} className="grid grid-cols-[5rem_minmax(0,1fr)] border-b border-r border-line">
        <dt className="whitespace-nowrap bg-label px-2 py-1.5 font-medium">{label}</dt>
        <dd className="break-words px-2 py-1.5">{value || '—'}</dd>
      </div>)}
    </dl>
    <div className="grid grid-cols-2 items-start gap-2.5">
      <AmountTable title="지급" items={slip.payments ?? []} total={slip.totalPayment} />
      <AmountTable title="공제" items={slip.deductions ?? []} total={slip.totalDeduction} />
    </div>
    <div className="flex flex-wrap items-center justify-between gap-2 bg-label px-3 py-2.5">
      <span className="font-bold">실지급액</span><strong className="text-2xl text-brand tabular-nums">{won(slip.netPay)}</strong>
    </div>
    {!!slip.calcMethods?.length && <table className="w-full table-fixed border-collapse">
      <caption className="pb-1.5 text-left font-bold text-brand">계산 방법</caption>
      <thead><tr><th scope="col" className={th + ' w-1/3'}>항목</th><th scope="col" className={th}>계산식</th></tr></thead>
      <tbody>{slip.calcMethods.map(({ name, formula }, index) => <tr key={index}>
        <th scope="row" className={td + ' break-words text-left font-medium'}>{name}</th>
        <td className={td + ' break-words'}>{formula}</td>
      </tr>)}</tbody>
    </table>}
    <dl className="flex flex-wrap gap-x-5 gap-y-1 border-t border-line pt-2 text-tool">
      {[
        ['근로일수', attendance.workDays == null ? '—' : quantity(attendance.workDays) + '일'],
        ['총 근로시간', attendance.workHours == null ? '—' : quantity(attendance.workHours) + '시간'],
        ['발급번호', slip.slipNo],
        ...(slip.companyName ? [['회사명', slip.companyName]] : []),
      ].map(([label, value]) => <div key={label} className="flex flex-wrap gap-x-1.5">
        <dt className="font-medium text-ink">{label}</dt><dd>{value}</dd>
      </div>)}
    </dl>
    {slip.footer && <p className="whitespace-pre-wrap break-words text-tool">{slip.footer}</p>}
  </article>
}
