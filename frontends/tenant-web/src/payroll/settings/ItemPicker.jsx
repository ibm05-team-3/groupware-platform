import { useState } from 'react'
import { Dialog } from '../components/Controls'
import { elementKinds } from './options'

/** [항목 선택] 사용 가능한 항목 ID를 체크해 선택한 항목을 호출 화면에 전달한다. */
export default function ItemPicker({ items, onClose, onSelect, title = '항목 추가' }) {
  const [selected, setSelected] = useState(new Set())
  function toggle(id, checked) {
    const next = new Set(selected)
    if (checked) next.add(id)
    else next.delete(id)
    setSelected(next)
  }
  return <Dialog title={title} submit="추가" onClose={onClose} onSubmit={() => {
    if (selected.size) onSelect(items.filter(({ id }) => selected.has(id)))
  }}>
    {items.length ? <div className="max-h-80 divide-y divide-line overflow-auto border border-line">
      {items.map(({ id, name, code, kind }) => <label key={id} className="flex items-center gap-3 p-2.5">
        <input type="checkbox" className="accent-check" checked={selected.has(id)}
          onChange={(event) => toggle(id, event.target.checked)} />
        <span className="font-medium">{name}</span><span className="text-xs text-tool">{code} · {elementKinds[kind]}</span>
      </label>)}
    </div> : <p className="p-2 text-tool">추가할 수 있는 항목이 없어요.</p>}
  </Dialog>
}
