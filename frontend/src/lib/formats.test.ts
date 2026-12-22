import { describe, expect, it } from 'vitest'
import { formatRows, playable } from './formats'

const ring = '{"standard":"not_legal","pioneer":"not_legal","modern":"banned","legacy":"legal","vintage":"legal","commander":"legal","duel":"banned","pauper":"not_legal"}'

describe('formatRows', () => {
  it('lists every format in a fixed order', () => {
    const rows = formatRows(ring, false)
    expect(rows.map((r) => r.format)).toEqual(['standard', 'pioneer', 'modern', 'legacy', 'vintage', 'commander', 'duel', 'pauper'])
    expect(rows.find((r) => r.format === 'modern')!.legality).toBe('banned')
    expect(rows.find((r) => r.format === 'standard')!.legality).toBe('notLegal')
  })
  it('shows a game changer in place of legal in Commander only', () => {
    const rows = formatRows(ring, true)
    expect(rows.find((r) => r.format === 'commander')!.legality).toBe('gameChanger')
    expect(rows.find((r) => r.format === 'legacy')!.legality).toBe('legal')
    expect(rows.filter((r) => playable(r.legality)).map((r) => r.label)).toEqual(['Legacy', 'Vintage', 'Commander'])
  })
  it('never marks a banned card as a game changer', () => {
    expect(formatRows('{"commander":"banned"}', true).find((r) => r.format === 'commander')!.legality).toBe('banned')
  })
  it('says banned as commander for Duel Commander, and counts it as playable', () => {
    const row = formatRows('{"duel":"restricted"}', true).find((r) => r.format === 'duel')!
    expect(row).toEqual({ format: 'duel', label: 'Duel', legality: 'commanderBan' })
    expect(playable(row.legality)).toBe(true)
  })
  it('says banned companion for Lutri in Commander and Duel, and leaves a real ban alone', () => {
    const lutri = (json: string) => formatRows(json, false, 'Lutri, the Spellchaser').map((r) => r.legality)
    expect(lutri('{"modern":"legal","commander":"legal","duel":"legal"}')).toEqual(['legal', 'companionBan', 'companionBan'])
    expect(lutri('{"commander":"banned"}')).toEqual(['banned'])
    expect(playable('companionBan')).toBe(true)
  })
  it('keeps restricted, and gives nothing without data', () => {
    expect(formatRows('{"vintage":"restricted"}', false).find((r) => r.format === 'vintage')!.legality).toBe('restricted')
    expect(formatRows(undefined, false)).toEqual([])
    expect(formatRows('{}', false)).toEqual([])
    expect(formatRows('not json', false)).toEqual([])
    expect(formatRows('{"commander":"legal"}', false).map((r) => r.format)).toEqual(['commander'])
  })
})
