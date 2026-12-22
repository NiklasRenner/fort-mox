import { describe, expect, it } from 'vitest'
import { money, moneyDelta, pct, pctChange, trendClass } from './format'

const nbsp = (s: string) => s.replace(/ /g, ' ')

describe('format', () => {
  it('formats cents as euros', () => {
    expect(nbsp(money(1247))).toBe('12,47 €')
    expect(money(null)).toBe('–')
  })

  it('formats deltas with a sign', () => {
    expect(nbsp(moneyDelta(320))).toBe('+3,20 €')
    expect(nbsp(moneyDelta(-320))).toBe('−3,20 €')
  })

  it('computes percentage change safely', () => {
    expect(pctChange(100, 150)).toBe(50)
    expect(pctChange(0, 150)).toBeNull()
    expect(pctChange(null, 150)).toBeNull()
    expect(pct(12.345)).toBe('+12.3%')
    expect(pct(-5)).toBe('−5.0%')
    expect(pct(-0.04)).toBe('0.0%')
  })

  it('classifies direction', () => {
    expect(trendClass(3)).toBe('gain')
    expect(trendClass(-3)).toBe('loss')
    expect(trendClass(0)).toBe('flat')
  })
})
