import { Field, inputClass } from '../components/Controls'

/** [선택 칸] 서버 코드에 대응하는 화면 값을 폼에 넣는다. */
export function SelectField({ label, options, blank, labelClass, ...props }) {
  return <Field label={label} labelClass={labelClass}><select className={inputClass} {...props}>
    {blank != null && <option value="">{blank}</option>}
    {Object.entries(options).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
  </select></Field>
}

/** [입력 칸] 문자·날짜·숫자를 서버 폼용 입력에 담는다. */
export function InputField({ label, labelClass, ...props }) {
  return <Field label={label} labelClass={labelClass}><input className={inputClass} {...props} /></Field>
}

/** [여부 칸] 폼과 그리드가 같은 토큰으로 선택을 표시한다. */
export function CheckField({ label, ...props }) {
  return <Field label={label}><input type="checkbox" className="accent-check m-2" {...props} /></Field>
}

/** [필드 오류] 서버 입력 실패에서 수정할 필드를 표시한다. */
export function ValidationFields({ error, fields }) {
  if (!error?.errors?.length) return null
  return <ul aria-label="입력 확인 목록" className="list-disc pl-5 text-check">
    {error.errors.map(({ field, code }, index) =>
      <li key={index}>{fields[field] ?? field} · {code === 'REQUIRED' ? '필수 입력이에요.' : '입력값을 확인해 주세요.'}</li>)}
  </ul>
}
