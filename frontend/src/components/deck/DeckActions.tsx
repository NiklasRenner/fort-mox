import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { api } from '../../api/client'
import { Button } from '../ui'

/** The panel open under the header. */
export type DeckTool = 'export' | 'import'

/** What you can do with the deck: open its stats, and a ⋯ menu for the rarer things. Sits at the end of the summary line. */
export default function DeckActions({ deckId, tool, setTool, stats, setStats }: {
  deckId: number; tool: DeckTool | null; setTool: (t: DeckTool | null) => void; stats: boolean; setStats: (s: boolean) => void
}) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [menu, setMenu] = useState(false)
  const [confirmDelete, setConfirmDelete] = useState(false)
  const remove = useMutation({
    mutationFn: () => api.deleteDeck(deckId),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['decks'] })
      navigate('/decks')
    },
  })
  const toggle = (t: DeckTool) => { setTool(tool === t ? null : t); setMenu(false) }
  return (
    <div className="deck-actions">
      <Button className="stats-toggle" active={stats} aria-expanded={stats} onClick={() => setStats(!stats)}>
        Stats
        <svg className={`chevron ${stats ? 'open' : ''}`} viewBox="0 0 12 12" width="12" height="12" aria-hidden fill="none"
             stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round"><path d="M2.5 4.5 6 8l3.5-3.5" /></svg>
      </Button>
      <Menu open={menu} setOpen={(o) => { setMenu(o); if (!o) setConfirmDelete(false) }} label="More: import, export, delete">
        <button type="button" role="menuitem" onClick={() => toggle('import')}>Import a list</button>
        <button type="button" role="menuitem" onClick={() => toggle('export')}>Export to Moxfield</button>
        {confirmDelete
          ? <>
            <button type="button" role="menuitem" className="danger" onClick={() => remove.mutate()} disabled={remove.isPending}>Delete for good</button>
            <button type="button" role="menuitem" onClick={() => setConfirmDelete(false)}>Keep the deck</button>
          </>
          : <button type="button" role="menuitem" onClick={() => setConfirmDelete(true)}>Delete deck…</button>}
      </Menu>
    </div>
  )
}

/** A ⋯ button that opens a small list of actions under it; Escape or a click outside closes it. */
function Menu({ open, setOpen, label, children }: { open: boolean; setOpen: (o: boolean) => void; label: string; children: React.ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const away = (e: PointerEvent) => { if (!box.current?.contains(e.target as Node)) setOpen(false) }
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('pointerdown', away)
    document.addEventListener('keydown', esc)
    return () => { document.removeEventListener('pointerdown', away); document.removeEventListener('keydown', esc) }
  }, [open, setOpen])
  return (
    <div className="menu-wrap" ref={box}>
      <Button className="icon-btn" aria-label={label} aria-haspopup="menu" aria-expanded={open} active={open} onClick={() => setOpen(!open)}>
        <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden fill="currentColor">
          <circle cx="5" cy="12" r="1.8" /><circle cx="12" cy="12" r="1.8" /><circle cx="19" cy="12" r="1.8" />
        </svg>
      </Button>
      {open && <div className="menu" role="menu">{children}</div>}
    </div>
  )
}
