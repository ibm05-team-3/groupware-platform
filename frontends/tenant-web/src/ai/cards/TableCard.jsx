/** 서버 표 → 제한된 행/열의 텍스트. 카드 안에서 가로/세로 스크롤하며 숫자는 오른쪽에 둔다. */
import { text } from '../cardRules.js'
export default function TableCard({ card }) {
  if (!Array.isArray(card.columns) || !Array.isArray(card.rows)) return null
  const columns = card.columns.slice(0, 10)
  return (
    <div className="overflow-hidden rounded-xl border border-line">
      <div className="max-h-80 overflow-auto">
        <table className="w-full border-collapse text-left text-sm">
          <thead className="sticky top-0 bg-label">
            <tr>
              {columns.map((column, index) => (
                <th
                  key={index}
                  className="border-b border-line px-3 py-2 font-medium whitespace-nowrap"
                >
                  {text(column)}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {card.rows.slice(0, 20).map((row, index) => (
              <tr key={index} className="border-b border-line last:border-0">
                {columns.map((column, cellIndex) => (
                  <td
                    key={cellIndex}
                    className={`px-3 py-2 ${typeof row?.[column] === 'number' ? 'text-right tabular-nums' : ''}`}
                  >
                    {text(row?.[column])}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {(card.columns.length > 10 || card.rows.length > 20) && (
        <p className="px-3 py-1 text-tool">…</p>
      )}
    </div>
  )
}
