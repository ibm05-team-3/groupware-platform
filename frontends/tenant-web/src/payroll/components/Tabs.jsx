import { useId } from 'react'

/** [탭] 선택 키로 패널을 바꾸고 화살표·Home·End로 이동한다. */
export default function Tabs({ label, tabs, active, onSelect, children, panelFor }) {
  const id = useId()
  function handleKey(event, index) {
    const next = { ArrowLeft: (index + tabs.length - 1) % tabs.length,
      ArrowRight: (index + 1) % tabs.length, Home: 0, End: tabs.length - 1 }[event.key]
    if (typeof next !== 'number') return
    event.preventDefault()
    event.currentTarget.parentElement.children[next].focus()
    onSelect(tabs[next][0])
  }
  return <>
    <div role="tablist" aria-label={label} className="flex flex-wrap border-b border-line">
      {tabs.map(([key, title], index) => <button key={key} type="button" role="tab" id={panelFor ? panelFor(key).tabId : id + key}
        aria-controls={panelFor ? panelFor(key).panelId : id + '-panel'} aria-selected={active === key} tabIndex={active === key ? 0 : -1}
        className={'border-b-2 px-4 py-2 ' + (active === key ? 'border-brand font-bold text-brand' : 'border-transparent text-ink')}
        onClick={() => onSelect(key)} onKeyDown={(event) => handleKey(event, index)}>{title}</button>)}
    </div>
    {panelFor ? children : <div className="min-w-0 space-y-2" role="tabpanel" id={id + '-panel'} aria-labelledby={id + active}>{children}</div>}
  </>
}
