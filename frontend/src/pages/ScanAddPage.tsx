import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { api } from '../api/client'
import type { ScanImportOutcome } from '../api/types'
import { ErrorBox, Loading } from '../components/Loading'
import PageArt from '../components/PageArt'
import DeckOptions from '../components/scan/DeckOptions'
import OwnedScans from '../components/scan/OwnedScans'
import { FinishRow, FixRow, RepeatRow, VersionRow } from '../components/scan/ScanRows'
import SessionPicker from '../components/scan/SessionPicker'
import { Button, ButtonLink, PageHeader, Panel } from '../components/ui'
import { plural } from '../lib/format'
import { SCAN_ART } from '../lib/pageArt'
import {
  decide, deckTarget, defaultChoice, defaultRepeatChoice, findRepeats, groupBySession, NO_DECK, pickSessions,
  repeatsToRemove, splitReady, type DeckChoice, type DuplicateChoice, type DuplicateGroup, type RepeatChoice,
  type RepeatGroup,
} from '../lib/scanImport'
import { useTask } from '../lib/useTask'

/** The steps, in the order you'd naturally go: what to add, what's wrong, finishes, what you have, the deck. */
const STEPS = [
  ['scans', 'Scans'], ['fix', 'Fix'], ['finish', 'Finishes'], ['owned', 'Already owned'], ['deck', 'Deck & add'],
] as const
type Step = (typeof STEPS)[number][0]

/**
 * Cards from the live scanner, waiting to go into the collection, as a short flow: pick the sessions, fix what
 * wasn't recognised, which version it is and what was read twice, check finishes, decide about cards you already have, optionally save
 * them as a deck, then add. Card and finish fixes are saved right away; the rest is decided at the final Add.
 */
export default function ScanAddPage() {
  const q = useQuery({ queryKey: ['scans-to-add'], queryFn: api.scansToAdd })
  const sessionsQ = useQuery({ queryKey: ['scan-sessions'], queryFn: api.scanSessions })
  const [params, setParams] = useSearchParams()
  const qc = useQueryClient()
  const [step, setStep] = useState<Step>('scans')
  const [result, setResult] = useState<ScanImportOutcome | null>(null)
  const [deck, setDeck] = useState<DeckChoice>(NO_DECK)
  const [repeatChoices, setRepeatChoices] = useState<Record<string, RepeatChoice>>({})
  const [ownedChoices, setOwnedChoices] = useState<Record<string, DuplicateChoice>>({})
  const { busy, error, run, clearError } = useTask()
  const forgetChoices = () => {
    setDeck(NO_DECK)
    setRepeatChoices({})
    setOwnedChoices({})
  }
  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['scan-sessions'] })
    return qc.invalidateQueries({ queryKey: ['scans-to-add'] })
  }

  if (q.isPending || sessionsQ.isPending) return <Loading />
  if (q.error) return <ErrorBox error={q.error} />
  const groups = groupBySession(q.data, sessionsQ.data ?? [])
  const selected = pickSessions(groups, params.get('sessions'))
  const list = groups.filter((g) => selected.includes(g.key)).flatMap((g) => g.entries)
  const single = selected.length === 1 ? groups.find((g) => g.key === selected[0])?.session : undefined
  const choose = (keys: string[]) => {
    setParams(keys.length ? { sessions: keys.join(',') } : {}, { replace: true })
    forgetChoices()
  }

  const unrecognised = list.filter((e) => e.problem)
  const unclear = list.filter((e) => !e.problem && e.versions.length > 1)
  const repeats = findRepeats(list)
  const repeatChoice = (g: RepeatGroup) => repeatChoices[g.key] ?? defaultRepeatChoice(g)
  const removed = repeatsToRemove(repeats, repeatChoice)
  const active = list.filter((e) => !removed.includes(e.photo.id))
  const { fresh, duplicates } = splitReady(active)
  const ownedChoice = (g: DuplicateGroup) => ownedChoices[g.key] ?? defaultChoice(g)
  const plan = decide(fresh, duplicates, ownedChoice)
  const cards = active.filter((e) => !e.problem)
  const stillUnclear = active.filter((e) => unclear.includes(e)).length
  const stillBroken = active.filter((e) => e.problem).length

  const counts: Record<Step, number> = {
    scans: list.length,
    fix: unrecognised.length + unclear.length + repeats.length,
    finish: 0,
    owned: duplicates.length,
    deck: 0,
  }
  const todo = [
    unrecognised.length > 0 && `${unrecognised.length} need a card`,
    unclear.length > 0 && `${unclear.length} need a version`,
    repeats.length > 0 && `${plural(repeats.length, 'card')} scanned twice in a row`,
  ].filter(Boolean)
  const index = STEPS.findIndex(([s]) => s === step)
  const next = STEPS[index + 1]
  const prev = STEPS[index - 1]
  const go = (s: Step) => { setStep(s); clearError(); window.scrollTo({ top: 0 }) }

  const add = () => run(async () => {
    const r = await api.acceptScans(plan.add, plan.skip, deckTarget(deck), removed)
    setResult(r)
    forgetChoices()
    setStep('scans')
    if (r.deckId != null) void qc.invalidateQueries({ queryKey: ['decks'] })
    void qc.invalidateQueries({ queryKey: ['collection'] })
    void qc.invalidateQueries({ queryKey: ['card'] })
    await refresh()
    window.scrollTo({ top: 0 })
  })

  return (
    <div className="stack">
      <PageArt {...SCAN_ART} />
      <PageHeader title="Add scanned cards" back={{ to: '/scan', label: 'Scan' }} />

      {result && (
        <p className="up" role="status">
          Added {plural(result.added, 'card')} to your collection
          {result.skipped > 0 && <>, took {result.skipped} off the list</>}
          {result.notAdded.length > 0 && <>; {result.notAdded.length} couldn't be added</>}.
          {result.deckId != null && <> {plural(result.deckCards, 'card')} went into the deck: <ButtonLink to={`/decks/${result.deckId}`} size="sm">Open deck</ButtonLink></>}
        </p>
      )}

      {groups.length === 0 ? (
        <Panel>
          <p className="muted">Nothing waiting. Cards you scan with the <Link to="/scan">scanner</Link> show up here.</p>
        </Panel>
      ) : (
        <>
          <ol className="flow-steps" aria-label="Steps">
            {STEPS.map(([s, label], i) => (
              <li key={s}>
                <button type="button" className={`${s === step ? 'on' : ''} ${i < index ? 'done' : ''}`}
                        aria-current={s === step ? 'step' : undefined} onClick={() => go(s)}>
                  <span className="step-n">{i + 1}</span>
                  <span className="step-label">{label}</span>
                  {counts[s] > 0 && <span className="step-count">{counts[s]}</span>}
                </button>
              </li>
            ))}
          </ol>

          {step === 'scans' && (
            <>
              <SessionPicker groups={groups} selected={selected} onChange={choose} onDeleted={refresh} />
              <p className="small muted">
                {plural(list.length, 'scan')} picked
                {todo.length > 0 && <>: {todo.join(', ')}</>}.
              </p>
            </>
          )}

          {step === 'fix' && (
            <>
              <Panel title="Not recognised" count={unrecognised.length} tone={unrecognised.length ? 'attention' : undefined}>
                {unrecognised.length === 0
                  ? <p className="muted small">Every scan was recognised.</p>
                  : (
                    <>
                      <p className="small muted">Find the card in the photo, or remove the scan. Scans you leave here stay on the list for later.</p>
                      <ul className="live-list">
                        {unrecognised.map((e) => <FixRow key={e.photo.id} entry={e} onChanged={refresh} />)}
                      </ul>
                    </>
                  )}
              </Panel>
              {unclear.length > 0 && (
                <Panel title="Which version?" count={unclear.length} tone="attention">
                  <p className="small muted">
                    The photo doesn't show clearly which version these are. Promos look like the regular card except for
                    a stamp in the lower right of the art; on others, compare the set code and number at the bottom left.
                  </p>
                  <ul className="live-list">
                    {unclear.map((e) => <VersionRow key={e.photo.id} entry={e} onChanged={refresh} />)}
                  </ul>
                </Panel>
              )}
              <Panel title="Scanned twice in a row" count={repeats.length}>
                {repeats.length === 0
                  ? <p className="muted small">No card was scanned twice in a row.</p>
                  : (
                    <>
                      <p className="small muted">
                        The same card right after itself is usually the scanner reading one card twice. Keep all if
                        you really have more copies (basic lands are kept by default).
                      </p>
                      <ul className="live-list">
                        {repeats.map((g) => (
                          <RepeatRow key={g.key} group={g} value={repeatChoice(g)}
                                     onChange={(v) => setRepeatChoices((c) => ({ ...c, [g.key]: v }))} />
                        ))}
                      </ul>
                    </>
                  )}
              </Panel>
            </>
          )}

          {step === 'finish' && (
            <Panel title="Finishes" count={cards.length}>
              <p className="small muted">Normal unless you pick another; cards that only come in foil are foil already.</p>
              <ul className="live-list">
                {cards.map((e) => <FinishRow key={e.photo.id} entry={e} onChanged={refresh} />)}
              </ul>
            </Panel>
          )}

          {step === 'owned' && (
            duplicates.length === 0
              ? <Panel title="Already owned"><p className="muted small">None of these are in your collection yet.</p></Panel>
              : <OwnedScans groups={duplicates} choice={ownedChoice} deck={deck.on}
                            onChange={(key, v) => setOwnedChoices((c) => ({ ...c, [key]: v }))}
                            onAll={(f) => setOwnedChoices(Object.fromEntries(duplicates.map((g) => [g.key, f(g)])))} />
          )}

          {step === 'deck' && (
            <Panel tone="attention">
              <DeckOptions value={deck} onChange={setDeck} cards={cards} defaultName={single?.name} />
              <div className="scan-summary">
                <p className="small">
                  {plural(plan.add.length, 'card')} into your collection
                  {plan.skip.length > 0 && <>, {plan.skip.length} skipped as already owned</>}
                  {removed.length > 0 && <>, {plural(removed.length, 'repeat')} removed</>}
                  {stillUnclear > 0 && <>; {stillUnclear} without a version picked go in as the suggested one</>}
                  {stillBroken > 0 && <>; {stillBroken} still need a fix and stay on the list</>}.
                </p>
                {error && <p className="down small">{error}</p>}
                <Button variant="primary" size="lg"
                        disabled={busy || plan.add.length + plan.skip.length + removed.length === 0
                          || (deck.on && deck.mode === 'existing' && deck.deckId == null)}
                        onClick={() => void add()}>
                  {busy ? 'Adding…' : `Add ${plural(plan.add.length, 'card')}${deck.on ? ' and save the deck' : ''}`}
                </Button>
              </div>
            </Panel>
          )}

          <div className="step-nav">
            {prev ? <Button variant="ghost" onClick={() => go(prev[0])}>← {prev[1]}</Button> : <span />}
            {next && <Button variant="primary" disabled={list.length === 0} onClick={() => go(next[0])}>Next: {next[1]}</Button>}
          </div>
        </>
      )}
    </div>
  )
}
