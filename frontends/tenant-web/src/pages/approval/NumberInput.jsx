/**
 * 천 단위 쉼표를 찍어 보여 주는 숫자 입력칸. type="number"는 쉼표를 표시할 수 없어 텍스트 입력으로 대신한다.
 * onChange에는 쉼표를 뺀 숫자 문자열을 넘기므로 호출하는 쪽은 기존처럼 Number()로 다루면 된다.
 *
 * @author 문경완
 */

import { useLayoutEffect, useRef } from 'react'
import { formatNumberInput, isPartialNumber, stripNumberFormat } from './approvalNumber.js'

/** 커서 앞에 있던 숫자·소수점 개수를 세어, 쉼표가 다시 찍힌 문자열에서 같은 위치를 찾는다. */
function caretAfterDigits(formatted, digitCount) {
  if (digitCount <= 0) return 0
  let seen = 0
  for (let i = 0; i < formatted.length; i += 1) {
    if (formatted[i] !== ',') seen += 1
    if (seen === digitCount) return i + 1
  }
  return formatted.length
}

function NumberInput({ value, onChange, className, ...rest }) {
  const inputRef = useRef(null)
  const pendingDigits = useRef(null)
  const display = formatNumberInput(value)

  // 쉼표가 바뀌어도 커서가 맨 끝으로 튀지 않게, 입력 직후 커서를 원래 숫자 자리로 되돌린다.
  useLayoutEffect(() => {
    const input = inputRef.current
    if (input && pendingDigits.current !== null && document.activeElement === input) {
      const position = caretAfterDigits(input.value, pendingDigits.current)
      input.setSelectionRange(position, position)
    }
    pendingDigits.current = null
  }, [display])

  function handleChange(event) {
    const typed = event.target.value
    const raw = stripNumberFormat(typed)
    if (!isPartialNumber(raw)) return
    const caret = event.target.selectionStart ?? typed.length
    pendingDigits.current = stripNumberFormat(typed.slice(0, caret)).length
    onChange(raw)
  }

  return (
    <input
      {...rest}
      ref={inputRef}
      type="text"
      inputMode="decimal"
      autoComplete="off"
      value={display}
      onChange={handleChange}
      className={className}
    />
  )
}

export default NumberInput
