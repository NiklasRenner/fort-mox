import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { api } from '../api/client'
import type { CardSummary, CollectionEntry } from '../api/types'
import CardTile from '../components/CardTile'
import CollectionFilters from '../components/CollectionFilters'
import PageArt from '../components/PageArt'
import { ErrorBox, Loading } from '../components/Loading'
import SearchFilters from '../components/SearchFilters'
import SearchSyntax from '../components/SearchSyntax'
import SyncedInput from '../components/SyncedInput'
import { Badge, Button, PageHeader, Segmented } from '../components/ui'
import { groupByCard, gridSorters, ownedCounts, ownedSorters, serverSort, sortFor, SORTS, worksForAll, type CardsSort } from '../lib/cardsView'
import {
  activeCount, applyFilter, emptyFilter, filterFromParams, filterToParams, gain, monthPct, totals, type CollectionFilter, type OwnedRow,
} from '../lib/collectionFilter'
import { cachedImage } from '../lib/images'
import { date, money, moneyDelta, pct, pctChange, trendClass } from '../lib/format'
import { filterCount as countFilters, readFilters, writeFilters } from '../lib/searchQuery'
import { copyValue } from '../lib/value'

type View = 'grid' | 'table'
const VIEW_KEY = 'fortmox.cards.view'
const PAGE = 60

/**
 * One card browser for your collection and the whole catalogue. The same query language, filters, sorts and views
 * work in both; the Owned switch picks the scope (scope=all in the URL means every card). Owned rows are collection
 * entries (printing + finish, with paid and gain), filtered by the product ids the backend says match the query.
 * The collection's headline numbers live on Home.
 */
export default function CardsPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const owned = params.get('scope') !== 'all'
  const perCard = params.get('all') !== '1'
  const sort = sortFor(params.get('sort'), owned, q)
  const filter = useMemo(() => filterFromParams(params), [params])
  const searchFilters = useMemo(() => readFilters(q), [q])
  const filterCount = countFilters(searchFilters) + (owned ? activeCount(filter) : 0)
  const [showFilters, setShowFilters] = useState(filterCount > 0)
  const [showSyntax, setShowSyntax] = useState(false)
  const [limit, setLimit] = useState(PAGE)
  const [view, setViewState] = useState<View>(() => (localStorage.getItem(VIEW_KEY) === 'table' ? 'table' : 'grid'))
  const setView = (v: View) => { setViewState(v); localStorage.setItem(VIEW_KEY, v) }
  const input = useRef<HTMLInputElement>(null)

  const update = (patch: Record<string, string | null>) => {
    // Functional form: always builds on the latest URL, even if an earlier update hasn't rendered yet.
    setParams((prev) => {
      const next = new URLSearchParams(prev)
      for (const [k, v] of Object.entries(patch)) {
        if (v) next.set(k, v)
        else next.delete(k)
      }
      return next
    }, { replace: true })
  }
  const setFilter = (f: CollectionFilter) => setParams((prev) => filterToParams(f, prev), { replace: true })

  useEffect(() => { setLimit(PAGE) }, [q, owned, sort, perCard])
  useEffect(() => {
    const el = input.current
    if (el) { el.focus({ preventScroll: true }); el.setSelectionRange(el.value.length, el.value.length) }
  }, [])

  // Your collection is loaded in both views: in the catalogue it marks the cards you own.
  const entries = useQuery({ queryKey: ['collection', 'entries'], queryFn: api.collection })
  const counts = useMemo(() => ownedCounts(entries.data ?? []), [entries.data])

  const hasQuery = q.trim() !== ''
  const matches = useQuery({
    queryKey: ['owned-matches', q],
    queryFn: () => api.ownedMatches(q),
    enabled: owned && hasQuery,
    placeholderData: keepPreviousData,
  })
  const matchSet = useMemo(() => (hasQuery && matches.data ? new Set(matches.data.ids) : null), [hasQuery, matches.data])
  // deck:x shows each card by the deck's printing, when you own that one
  const preferred = useMemo(() => new Set(hasQuery ? matches.data?.preferred ?? [] : []), [hasQuery, matches.data])
  const shown = useMemo(() => {
    if (!owned || !entries.data || (hasQuery && !matches.data)) return []
    const rows: OwnedRow[] = applyFilter(entries.data, filter, matchSet)
    return (perCard ? groupByCard(rows, preferred) : rows).sort((view === 'grid' && gridSorters[sort]) || ownedSorters[sort])
  }, [owned, entries.data, hasQuery, matches.data, filter, matchSet, preferred, sort, perCard, view])
  const ownedTotal = useMemo(() => (perCard ? groupByCard(entries.data ?? []) : entries.data ?? []).length, [entries.data, perCard])
  const sum = useMemo(() => totals(shown), [shown])

  const searchQuery = { q, unique: perCard, sort: serverSort(sort), limit }
  const results = useQuery({
    queryKey: ['search', searchQuery],
    queryFn: () => api.search(searchQuery),
    enabled: !owned,
    placeholderData: keepPreviousData,
  })

  const queryError = owned ? matches.error : results.error
  const busy = owned ? matches.isFetching : results.isFetching
  const firstCard = owned ? shown[0]?.card : results.data?.cards[0]

  return (
    <div className="stack">
      <PageArt src={firstCard?.imageArtCrop} artist={firstCard?.artist} />
      <PageHeader title="Cards"
                  subtitle={owned ? 'Your collection. Switch to All cards to search every Magic card on Cardmarket.'
                    : 'Every Magic card on Cardmarket. Cards you own are marked.'}
                  actions={<Segmented label="Which cards" value={owned ? 'owned' : 'all'}
                                      onChange={(v) => update({ scope: v === 'all' ? 'all' : null })}
                                      options={[['owned', 'Owned'], ['all', 'All cards']]} />} />

      <form className="toolbar" role="search" onSubmit={(e) => e.preventDefault()}>
        <SyncedInput ref={input} type="search" className="grow big" value={q} onCommit={(v) => update({ q: v || null })}
                     placeholder="Name, or e.g. t:goblin c:r mv<=3 otag:removal" aria-label="Search cards" />
        <Button active={showSyntax} onClick={() => setShowSyntax(!showSyntax)} aria-expanded={showSyntax}>Syntax</Button>
      </form>
      {showSyntax && <SearchSyntax onPick={(example) => update({ q: example })} />}

      <div className="toolbar">
        <Button active={showFilters || filterCount > 0} onClick={() => setShowFilters(!showFilters)} aria-expanded={showFilters}>
          Filters{filterCount > 0 && <span className="count">{filterCount}</span>}
        </Button>
        <select value={sort} onChange={(e) => update({ sort: e.target.value })} aria-label="Sort">
          {SORTS.filter((s) => owned || worksForAll(s.id)).map((s) => <option key={s.id} value={s.id}>{s.label}</option>)}
        </select>
        <Segmented label="Printings" value={perCard ? 'one' : 'all'} onChange={(v) => update({ all: v === 'all' ? '1' : null })}
                   options={[['one', 'One per card'], ['all', 'Every printing']]} />
        <Segmented label="View" value={view} onChange={setView} options={[['grid', 'Grid'], ['table', 'Table']]} />
        {(q || (owned && activeCount(filter) > 0)) && (
          <Button variant="ghost" onClick={() => setParams((prev) => {
            const next = filterToParams(emptyFilter, prev)
            next.delete('q')
            return next
          }, { replace: true })}>Clear</Button>
        )}
      </div>

      {showFilters && (
        <>
          <SearchFilters value={searchFilters} onChange={(f) => update({ q: writeFilters(q, f) || null })} />
          {owned
            ? <CollectionFilters entries={entries.data ?? []} filter={filter} onChange={setFilter} />
            : <p className="filter-note">Finish, bought date and gain filters are for your cards: switch to Owned to use them.</p>}
        </>
      )}
      {owned && <FilterChips filter={filter} onChange={setFilter} />}

      {queryError && <ErrorBox error={queryError} />}
      {busy && <div className="searching" aria-hidden />}

      {owned
        ? <OwnedResults entries={entries} shown={shown} total={ownedTotal} perCard={perCard} sum={sum} filtered={hasQuery || activeCount(filter) > 0}
                        waiting={hasQuery && !matches.data && !matches.error} view={view} />
        : <CatalogResults cards={results.data?.cards} loading={results.isLoading} count={results.data?.count} perCard={perCard}
                          sort={sort} view={view} owned={(c) => counts.of(c, perCard)} limit={limit}
                          onMore={() => setLimit(limit + PAGE)} />}
    </div>
  )
}

/** The collection-only filters, as chips: they aren't in the search text, so they'd otherwise be easy to forget. */
function FilterChips({ filter, onChange }: { filter: CollectionFilter; onChange: (f: CollectionFilter) => void }) {
  const chips: [string, Partial<CollectionFilter>][] = []
  if (filter.finish !== 'all') chips.push([filter.finish === 'foil' ? 'Foil copies' : 'Non-foil copies', { finish: 'all' }])
  if (filter.boughtFrom || filter.boughtTo) {
    chips.push([`Bought ${filter.boughtFrom ? date(filter.boughtFrom) : '…'} – ${filter.boughtTo ? date(filter.boughtTo) : '…'}`,
      { boughtFrom: '', boughtTo: '' }])
  }
  if (filter.gain !== 'all') chips.push([filter.gain === 'up' ? 'Gained since bought' : 'Lost since bought', { gain: 'all' }])
  if (chips.length === 0) return null
  return (
    <div className="chips">
      {chips.map(([label, reset]) => (
        <button key={label} type="button" className="chip" onClick={() => onChange({ ...filter, ...reset })}
                aria-label={`Remove filter: ${label}`}>
          {label} <span className="chip-x" aria-hidden>×</span>
        </button>
      ))}
    </div>
  )
}

function OwnedResults({ entries, shown, total, perCard, sum, filtered, waiting, view }: {
  entries: { isLoading: boolean; error: unknown; data?: CollectionEntry[] }
  shown: OwnedRow[]
  total: number
  perCard: boolean
  sum: ReturnType<typeof totals>
  filtered: boolean
  waiting: boolean
  view: View
}) {
  const navigate = useNavigate()
  if (entries.isLoading || waiting) return <Loading what="Searching your cards" />
  if (entries.error) return <ErrorBox error={entries.error} />
  if ((entries.data ?? []).length === 0) {
    return <p className="empty">You have no cards yet. Import Cardmarket orders under <Link to="/settings/import">Settings</Link>,
      or switch to All cards to search.</p>
  }
  return (
    <>
      <div className="totals small">
        <span>{shown.length} of {total} {perCard ? 'cards' : 'printings'} · {sum.cards} copies</span>
        {filtered && shown.length > 0 && (
          <>
            <span>Value <b>{money(sum.valueCents)}</b></span>
            <span>Paid <b>{money(sum.paidCents)}</b></span>
            <span className={trendClass(sum.gainCents)}>
              {moneyDelta(sum.gainCents)} {sum.paidCents > 0 && `(${pct(pctChange(sum.paidCents, sum.paidCents + sum.gainCents))})`}
            </span>
          </>
        )}
      </div>
      {shown.length === 0 && <p className="empty">None of your cards match. Switch to All cards to search every card.</p>}
      {view === 'grid' ? (
        <div className="grid">
          {shown.map((e) => (
            <CardTile key={`${e.card.idProduct}-${e.foil}`} card={e.card} foil={e.cardFoil ?? e.foil} quantity={e.quantity} />
          ))}
        </div>
      ) : (
        <div className="table-box table-scroll">
          <table className="table hoverable data">
            <thead>
              <tr><th>Card</th><th>Set</th><th className="num">Qty</th><th className="num">Each</th>
                <th className="num">Value</th><th className="num">Paid</th><th className="num">Gain</th><th className="num">Month</th></tr>
            </thead>
            <tbody>
              {shown.map((e) => (
                <tr key={`${e.card.idProduct}-${e.foil}`} className="clickable" onClick={() => navigate(`/card/${e.card.idProduct}`)}>
                  <td>
                    <span className="cell-name">
                      <RowArt card={e.card} />
                      <Link to={`/card/${e.card.idProduct}`} onClick={(ev) => ev.stopPropagation()}>{e.card.name}</Link>
                      {e.foil && <Badge tone="foil">Foil</Badge>}
                      {e.parts && <span className="muted small">{e.parts.length} printings</span>}
                    </span>
                  </td>
                  <SetCell card={e.card} />
                  <td className="num muted">{e.quantity}</td>
                  <td className="num muted">{money(e.unitValueCents)}</td>
                  <td className="num">{money(e.valueCents)}</td>
                  <td className="num muted">{e.pricedQuantity ? money(e.paidCents) : '–'}</td>
                  <td className={`num ${trendClass(gain(e))}`}>{e.pricedQuantity ? moneyDelta(gain(e)) : '–'}</td>
                  <td className={`num ${trendClass(monthPct(e))}`}>{pct(monthPct(e))}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}

function CatalogResults({ cards, loading, count, perCard, sort, view, owned, limit, onMore }: {
  cards?: CardSummary[]
  loading: boolean
  count?: number
  perCard: boolean
  sort: CardsSort
  view: View
  owned: (c: CardSummary) => number
  limit: number
  onMore: () => void
}) {
  const navigate = useNavigate()
  if (loading) return <Loading what="Searching" />
  if (!cards) return null
  return (
    <>
      <div className="totals small">
        {count !== undefined && (
          <span>{count.toLocaleString()} {perCard ? (count === 1 ? 'card' : 'cards') : (count === 1 ? 'printing' : 'printings')}</span>
        )}
        {sort.startsWith('value') && (
          <span>{perCard ? 'Each card at its cheapest printing. ' : ''}Cards without a price are left out.</span>
        )}
      </div>
      {cards.length === 0 && <p className="empty">No cards found.</p>}
      {view === 'grid' ? (
        <div className="grid">
          {cards.map((c) => <CardTile key={c.idProduct} card={c} owned={owned(c)} />)}
        </div>
      ) : cards.length > 0 && (
        <div className="table-box table-scroll">
          <table className="table hoverable data">
            <thead>
              <tr><th>Card</th><th>Set</th><th>Rarity</th><th className="num">Released</th><th className="num">Value</th>
                <th className="num">Owned</th></tr>
            </thead>
            <tbody>
              {cards.map((c) => (
                <tr key={c.idProduct} className="clickable" onClick={() => navigate(`/card/${c.idProduct}`)}>
                  <td>
                    <span className="cell-name">
                      <RowArt card={c} />
                      <Link to={`/card/${c.idProduct}`} onClick={(ev) => ev.stopPropagation()}>{c.name}</Link>
                    </span>
                  </td>
                  <SetCell card={c} />
                  <td className="muted">{c.rarity ?? '–'}</td>
                  <td className="num muted">{c.releasedAt?.slice(0, 4) ?? '–'}</td>
                  <td className="num">{money(copyValue(c, false))}</td>
                  <td className="num">{owned(c) || ''}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {cards.length >= limit && <Button variant="ghost" className="center" onClick={onMore}>Show more</Button>}
    </>
  )
}

/** A sliver of the card's art at the start of its table row; the name next to it says what it is. */
function RowArt({ card }: { card: CardSummary }) {
  const url = cachedImage(card.imageArtCrop)
  return url ? <img className="row-art" src={url} alt="" loading="lazy" /> : <span className="row-art" />
}

function SetCell({ card }: { card: CardSummary }) {
  return (
    <td title={card.setName ?? ''}>
      <span className="set-code">{card.setCode?.toUpperCase() ?? '—'}</span>
      {card.collectorNumber && <span className="muted set-code"> #{card.collectorNumber}</span>}
    </td>
  )
}
