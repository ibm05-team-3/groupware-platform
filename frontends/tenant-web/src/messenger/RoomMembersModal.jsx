/**
 * 그룹 대화방의 대화 상대 창. 현재 멤버를 보여 주고, 직원을 초대하거나 방에서 나갈 수 있다.
 * 초대는 방 멤버 누구나 할 수 있고, 나가기는 본인만 한다. (내보내기는 없다)
 */

import { useEffect, useRef, useState } from 'react'
import Avatar from './Avatar'
import { messengerErrorMessage } from './messengerApi'
import { useMessenger } from './messengerContext'
import { useEmployeeSearch } from './useEmployeeSearch'

function ModalShell({ title, titleId, onClose, onBack, children }) {
  return (
    <div
      className="fixed inset-0 z-50 grid place-items-center bg-ink/45 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="flex h-[min(560px,86vh)] w-full max-w-[420px] flex-col overflow-hidden rounded-xl border border-line bg-white shadow-xl"
      >
        <header className="flex items-center justify-between gap-2 border-b border-line px-4 py-3">
          <div className="flex min-w-0 items-center gap-2">
            {onBack && (
              <button
                type="button"
                aria-label="뒤로"
                onClick={onBack}
                className="rounded border border-line px-1.5 text-xs text-tool hover:bg-label"
              >
                ←
              </button>
            )}
            <h2 id={titleId} className="truncate text-sm font-semibold text-ink">
              {title}
            </h2>
          </div>
          <button
            type="button"
            aria-label="닫기"
            onClick={onClose}
            className="rounded border border-line px-1.5 text-xs text-tool hover:bg-label"
          >
            ✕
          </button>
        </header>
        {children}
      </div>
    </div>
  )
}

/** 직원을 골라 초대하는 화면. 이미 방에 있는 직원은 목록에 나오지 않는다. */
function InviteView({ roomId, memberIds, onBack, onClose, onInvited }) {
  const { inviteMembers } = useMessenger()
  const { keywordInput, setKeywordInput, rows, loading, error, hasMore, loadMore } = useEmployeeSearch()
  const [selected, setSelected] = useState(() => new Map())
  const [inviting, setInviting] = useState(false)
  const [inviteError, setInviteError] = useState('')
  const searchRef = useRef(null)

  useEffect(() => {
    searchRef.current?.focus()
  }, [])

  function toggle(employee) {
    if (inviting) return
    const next = new Map(selected)
    if (next.has(employee.id)) next.delete(employee.id)
    else next.set(employee.id, employee)
    setSelected(next)
  }

  async function submit() {
    if (selected.size === 0 || inviting) return
    setInviting(true)
    setInviteError('')
    try {
      await inviteMembers(roomId, [...selected.keys()])
      onInvited()
    } catch (failure) {
      setInviteError(messengerErrorMessage(failure, '초대하지 못했습니다.'))
      setInviting(false)
    }
  }

  const candidates = rows.filter((employee) => !memberIds.has(employee.id))

  return (
    <ModalShell title="대화 상대 초대" titleId="invite-members-title" onClose={onClose} onBack={inviting ? null : onBack}>
      <div className="flex min-h-0 flex-1 flex-col gap-2.5 px-4 py-3">
        <input
          ref={searchRef}
          type="search"
          value={keywordInput}
          onChange={(event) => setKeywordInput(event.target.value)}
          placeholder="이름 검색"
          aria-label="직원 검색"
          className="w-full shrink-0 rounded-lg border border-line px-2.5 py-2 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand"
        />

        {selected.size > 0 && (
          <ul className="flex max-h-16 shrink-0 flex-wrap gap-1.5 overflow-y-auto" aria-label="선택한 직원">
            {[...selected.values()].map((employee) => (
              <li key={employee.id}>
                <button
                  type="button"
                  onClick={() => toggle(employee)}
                  title="선택 해제"
                  className="rounded-full border border-brand bg-brand/10 px-2.5 py-0.5 text-xs font-semibold text-brand hover:bg-brand/20"
                >
                  {employee.name} ✕
                </button>
              </li>
            ))}
          </ul>
        )}

        <ul className="grid min-h-0 flex-1 content-start gap-0.5 overflow-y-auto">
          {candidates.map((employee) => {
            const checked = selected.has(employee.id)
            const meta = [employee.departmentName, employee.positionName].filter(Boolean).join(' · ')
            return (
              <li key={employee.id}>
                <button
                  type="button"
                  disabled={inviting}
                  aria-pressed={checked}
                  onClick={() => toggle(employee)}
                  className={`flex w-full items-center gap-2.5 rounded-md px-1.5 py-1.5 text-left disabled:cursor-wait ${
                    checked ? 'bg-brand/10' : 'hover:bg-label'
                  }`}
                >
                  <Avatar name={employee.name} size="sm" />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-sm font-semibold text-ink">
                      {employee.name}
                      {employee.empNo && <span className="ml-1.5 text-[11px] font-normal text-tool">{employee.empNo}</span>}
                    </span>
                    <span className="block truncate text-[11px] text-tool">{meta || '소속 없음'}</span>
                  </span>
                  <span
                    aria-hidden="true"
                    className={`grid h-4 w-4 shrink-0 place-items-center rounded border text-[10px] ${
                      checked ? 'border-brand bg-brand text-white' : 'border-line bg-white'
                    }`}
                  >
                    {checked ? '✓' : ''}
                  </span>
                </button>
              </li>
            )
          })}

          {!loading && !error && candidates.length === 0 && (
            <li className="rounded-md bg-label py-3 text-center text-xs text-tool">초대할 수 있는 직원이 없습니다.</li>
          )}
          {loading && (
            <li role="status" className="py-3 text-center text-xs text-tool">
              불러오는 중…
            </li>
          )}
          {hasMore && !loading && (
            <li>
              <button
                type="button"
                onClick={loadMore}
                className="w-full rounded-md border border-line py-1.5 text-xs font-semibold text-ink hover:bg-label"
              >
                더 보기
              </button>
            </li>
          )}
        </ul>

        {(error || inviteError) && (
          <p role="alert" className="shrink-0 text-xs text-rose-600">
            {inviteError || error}
          </p>
        )}
      </div>

      <footer className="flex items-center justify-between gap-2 border-t border-line px-4 py-2.5 text-xs text-tool">
        <span aria-live="polite">선택 {selected.size}명</span>
        <button
          type="button"
          disabled={selected.size === 0 || inviting}
          onClick={submit}
          className="rounded-lg bg-brand px-4 py-1.5 text-xs font-semibold text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:bg-line disabled:text-tool"
        >
          {inviting ? '초대하는 중…' : '초대하기'}
        </button>
      </footer>
    </ModalShell>
  )
}

/** 현재 멤버 목록과 초대·나가기 버튼. */
function MembersView({ room, me, onClose, onInvite, onLeft }) {
  const { leaveRoom } = useMessenger()
  const [confirming, setConfirming] = useState(false)
  const [leaving, setLeaving] = useState(false)
  const [error, setError] = useState('')

  async function leave() {
    if (leaving) return
    setLeaving(true)
    setError('')
    try {
      await leaveRoom(room.id)
      onLeft()
    } catch (failure) {
      setError(messengerErrorMessage(failure, '대화방에서 나가지 못했습니다.'))
      setLeaving(false)
    }
  }

  return (
    <ModalShell title={`대화 상대 ${room.members.length}명`} titleId="room-members-title" onClose={onClose}>
      <ul className="grid min-h-0 flex-1 content-start gap-0.5 overflow-y-auto px-4 py-3">
        {room.members.map((member) => (
          <li key={member.employeeId} className="flex items-center gap-2.5 rounded-md px-1.5 py-1.5">
            <Avatar name={member.name} size="sm" />
            <span className="min-w-0 flex-1">
              <span className="block truncate text-sm font-semibold text-ink">
                {member.name}
                {member.employeeId === me && (
                  <span className="ml-1.5 rounded-full bg-label px-1.5 py-px text-[10px] font-semibold text-tool">나</span>
                )}
              </span>
              <span className="block truncate text-[11px] text-tool">{member.departmentName || '소속 없음'}</span>
            </span>
          </li>
        ))}
      </ul>

      {error && (
        <p role="alert" className="px-4 pb-2 text-xs text-rose-600">
          {error}
        </p>
      )}

      <footer className="border-t border-line px-4 py-2.5">
        {confirming ? (
          <div className="flex flex-col gap-2">
            <p className="text-xs text-ink">이 대화방에서 나갈까요? 나가면 내 대화방 목록에서 사라집니다.</p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                disabled={leaving}
                onClick={() => setConfirming(false)}
                className="rounded-lg border border-line px-3 py-1.5 text-xs font-semibold text-ink hover:bg-label disabled:cursor-wait"
              >
                취소
              </button>
              <button
                type="button"
                disabled={leaving}
                onClick={leave}
                className="rounded-lg bg-rose-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-rose-700 disabled:cursor-wait disabled:opacity-60"
              >
                {leaving ? '나가는 중…' : '나가기'}
              </button>
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-between gap-2">
            <button
              type="button"
              onClick={() => setConfirming(true)}
              className="rounded-lg border border-rose-300 px-3 py-1.5 text-xs font-semibold text-rose-600 hover:bg-rose-50"
            >
              대화방 나가기
            </button>
            <button
              type="button"
              onClick={onInvite}
              className="rounded-lg bg-brand px-4 py-1.5 text-xs font-semibold text-white hover:bg-brand-dark"
            >
              초대하기
            </button>
          </div>
        )}
      </footer>
    </ModalShell>
  )
}

function RoomMembersModal({ room, me, onClose, onLeft }) {
  const [view, setView] = useState('members') // members | invite

  useEffect(() => {
    function onKeyDown(event) {
      if (event.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [onClose])

  if (view === 'invite') {
    return (
      <InviteView
        roomId={room.id}
        memberIds={new Set(room.members.map((member) => member.employeeId))}
        onBack={() => setView('members')}
        onClose={onClose}
        onInvited={() => setView('members')}
      />
    )
  }
  return <MembersView room={room} me={me} onClose={onClose} onInvite={() => setView('invite')} onLeft={onLeft} />
}

export default RoomMembersModal
