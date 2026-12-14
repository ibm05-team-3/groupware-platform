import { downloadBlob } from '../api'

/** 화면에서 읽은 표를 CSV로 저장한다. 문자열이 수식으로 실행되지 않게 이스케이프한다. */
export function exportRows(name, columns, rows) {
  function cell(value) {
    if (value == null) return ''
    if (typeof value === 'number') return String(value)
    const text = String(value)
    return '"' + (/^[\s]*[=+@-]|^[\t\r\n]/.test(text) ? "'" : '') + text.replaceAll('"', '""') + '"'
  }
  const lines = [columns.map(([label]) => label), ...rows.map((row) => columns.map(([, get]) => get(row)))]
  downloadBlob(new Blob(['\uFEFF' + lines.map((line) => line.map(cell).join(',')).join('\r\n')],
    { type: 'text/csv;charset=utf-8' }), name + '.csv')
}
