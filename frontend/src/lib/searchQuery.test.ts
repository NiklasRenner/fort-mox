import { describe, expect, it } from 'vitest'
import { NO_FILTERS, filterCount, readFilters, writeFilters } from './searchQuery'

describe('readFilters', () => {
  it('reads top-level filter terms', () => {
    expect(readFilters('bolt (r:rare | r:m) is:owned p:1-10 y:2010-2015')).toEqual({
      rarities: ['rare', 'mythic'], minPrice: 100, maxPrice: 1000, fromYear: '2010', toYear: '2015',
    })
    expect(readFilters('p:-0,5 y:2020 o:draw r:c')).toEqual({
      rarities: ['common'], minPrice: null, maxPrice: 50, fromYear: '2020', toYear: '2020',
    })
    expect(readFilters('p:50- y:-2002')).toMatchObject({ minPrice: 5000, maxPrice: null, fromYear: '', toYear: '2002' })
  })

  it('ignores terms that are negated, inside other groups, or under a top-level or', () => {
    expect(readFilters('!r:rare (t:goblin p:1-) r:x')).toEqual(NO_FILTERS)
    expect(readFilters('bolt | p:1-')).toEqual(NO_FILTERS)
    expect(filterCount(readFilters('bolt p:1- r:rare'))).toBe(2)
  })
})

describe('writeFilters', () => {
  it('replaces the filter terms and keeps the rest as typed', () => {
    expect(writeFilters('t:goblin p:1- c:r', { ...NO_FILTERS, minPrice: 200 })).toBe('t:goblin c:r p:2-')
    expect(writeFilters('bolt', { ...NO_FILTERS, rarities: ['mythic', 'rare'], fromYear: '2020', toYear: '2020' }))
      .toBe('bolt (r:rare | r:mythic) y:2020')
    expect(writeFilters('bolt (r:rare | r:mythic) is:owned', { ...NO_FILTERS, rarities: ['rare'] })).toBe('bolt is:owned r:rare')
    expect(writeFilters('', { ...NO_FILTERS, maxPrice: 100 })).toBe('p:-1')
  })

  it('drops an "and" the removed term leaves behind', () => {
    expect(writeFilters('bolt & p:1-', NO_FILTERS)).toBe('bolt')
    expect(writeFilters('p:1- and bolt', NO_FILTERS)).toBe('bolt')
  })

  it('wraps a top-level or before adding filters', () => {
    expect(writeFilters('t:goblin or t:elf', { ...NO_FILTERS, rarities: ['rare'] })).toBe('(t:goblin or t:elf) r:rare')
    expect(readFilters('(t:goblin or t:elf) r:rare').rarities).toEqual(['rare'])
  })

  it('writes only complete years', () => {
    expect(writeFilters('bolt', { ...NO_FILTERS, fromYear: '20' })).toBe('bolt')
    expect(writeFilters('bolt', { ...NO_FILTERS, fromYear: '2010' })).toBe('bolt y:2010-')
  })
})
