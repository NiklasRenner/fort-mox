import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams } from 'react-router'
import { api } from '../api/client'
import type { SearchSort } from '../api/types'
import CardTile from '../components/CardTile'
import SearchFilters, { activeSearchFilters, searchFiltersFromParams, searchFiltersToPatch } from '../components/SearchFilters'
import { ErrorBox, Loading } from '../components/Loading'
import SyncedInput from '../components/SyncedInput'
import { Button, PageHeader, Segmented } from '../components/ui'

const PAGE = 60

export default function SearchPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const set = params.get('set') ?? ''
  const unique = params.get('all') !== '1'
  const sort = (params.get('sort') as SearchSort) ?? 'RELEVANCE'
  const filters = useMemo(() => searchFiltersFromParams(params), [params])
  const filterCount = activeSearchFilters(filters)
  const [showFilters, setShowFilters] = useState(filterCount > 0)
  const [limit, setLimit] = useState(PAGE)
  const input = useRef<HTMLInputElement>(null)

  const update = (patch: Record<string, string | null>) => {
    // Functional form: always builds on the latest URL, even if an earlier update hasn't rendered yet.
    setParams((prev) => {
      const next = new URLSearchParams(prev)
      for (const [k, v] of Object.entries(patch)) v ? next.set(k, v) : next.delete(k)
      return next
    }, { replace: true })
  }

  // Search as you type: each box follows into the URL (and so the query) once typing pauses for 300 ms.
  useEffect(() => { setLimit(PAGE) }, [q, set])

  // Keep typing where the header box left off: caret at the end, not the start.
  useEffect(() => {
    const el = input.current
    if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length) }
  }, [])

  // Complete years only, so typing "20" doesn't search for the year 20.
  const releasedFrom = filters.fromYear.length === 4 ? `${filters.fromYear}-01-01` : undefined
  const releasedTo = filters.toYear.length === 4 ? `${filters.toYear}-12-31` : undefined
  const enabled = q.length >= 2 || set.length >= 2 || filterCount > 0
  const query = {
    q, set, unique, sort, limit, rarity: filters.rarities.join(','), owned: filters.owned,
    minPrice: filters.minPrice ?? undefined, maxPrice: filters.maxPrice ?? undefined, releasedFrom, releasedTo,
  }
  const results = useQuery({
    queryKey: ['search', query],
    queryFn: () => api.search(query),
    enabled,
    placeholderData: keepPreviousData,
  })

  return (
    <div className="stack">
      <PageHeader title="Search" subtitle="Every Magic card on Cardmarket, not just the ones you own." />
      <form className="toolbar" role="search" onSubmit={(e) => e.preventDefault()}>
        <SyncedInput ref={input} type="search" className="grow big" value={q} onCommit={(v) => update({ q: v })}
                     placeholder="Card name, e.g. Lightning Bolt" aria-label="Card name" />
        <SyncedInput value={set} onCommit={(v) => update({ set: v })} placeholder="Set (optional)" aria-label="Set" />
      </form>
      <div className="toolbar">
        <Segmented label="Printings" value={unique ? 'one' : 'all'} onChange={(v) => update({ all: v === 'all' ? '1' : null })}
                   options={[['one', 'One per card'], ['all', 'Every printing']]} />
        <select value={sort} onChange={(e) => update({ sort: e.target.value === 'RELEVANCE' ? null : e.target.value })} aria-label="Sort">
          <option value="RELEVANCE">Best match</option>
          <option value="PRICE_DESC">Price: high to low</option>
          <option value="PRICE_ASC">Price: low to high</option>
          <option value="NEWEST">Newest</option>
          <option value="NAME">Name</option>
        </select>
        <Button active={showFilters || filterCount > 0} onClick={() => setShowFilters(!showFilters)} aria-expanded={showFilters}>
          Filters{filterCount > 0 && <span className="count">{filterCount}</span>}
        </Button>
        {sort.startsWith('PRICE') && (
          <span className="muted small">
            {unique ? 'Each card at its cheapest printing. ' : ''}Cards without a price are left out.
          </span>
        )}
      </div>

      {showFilters && <SearchFilters value={filters} onChange={(f) => { update(searchFiltersToPatch(f)); setLimit(PAGE) }} />}

      {!enabled && <p className="empty">Type at least two letters of a card name, or a set.</p>}
      {results.isLoading && <Loading what="Searching" />}
      {enabled && results.isFetching && !results.isLoading && <div className="searching" aria-hidden />}
      {results.error && <ErrorBox error={results.error} />}
      {results.data && results.data.length === 0 && <p className="empty">No cards found.</p>}
      {results.data && results.data.length > 0 && (
        <>
          <div className="grid">
            {results.data.map((c) => <CardTile key={c.idProduct} card={c} />)}
          </div>
          {results.data.length >= limit && (
            <Button variant="ghost" className="center" onClick={() => setLimit(limit + PAGE)}>Show more</Button>
          )}
        </>
      )}
    </div>
  )
}
