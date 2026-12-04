/** 카드 종류만 선택한다. 링크/경로 검사는 기존 순수 규칙을 그대로 사용한다. */
import { useNavigate } from 'react-router'
import { shortcutPath, citationUrl, text } from '../cardRules.js'
import ConfirmationCard from './ConfirmationCard.jsx'
import TableCard from './TableCard.jsx'
import { Icon } from '../icons.jsx'
export default function AiCard({ card, historical = false }) {
  const navigate = useNavigate()
  if (!card || typeof card !== 'object') return null
  if (card.type === 'confirm')
    return <ConfirmationCard card={card} historical={historical} />
  if (card.type === 'table') return <TableCard card={card} />
  if (card.type === 'shortcut') {
    const path = shortcutPath(card.path)
    return path ? (
      <button
        onClick={() => navigate(path)}
        className="inline-flex items-center gap-2 rounded-full border border-line px-4 py-2 text-brand hover:bg-brand/5"
      >
        {text(card.title || card.label || path)} 화면으로 <Icon name="arrow" />
      </button>
    ) : null
  }
  if (card.type === 'citation') {
    const url = citationUrl(card.url)
    const label = text(card.title || url)
    return (
      <span className="inline-flex rounded-full border border-line bg-label px-3 py-1 text-xs text-tool">
        {url ? (
          <a href={url} target="_blank" rel="noopener noreferrer">
            {label}
          </a>
        ) : (
          label
        )}
      </span>
    )
  }
  return null
}
