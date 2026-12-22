import { describe, expect, it } from 'vitest'
import { strongestColor } from './artColor'

const px = (count: number, ...rgb: number[]) => Array.from({ length: count }, () => [...rgb, 255]).flat()

describe('strongestColor', () => {
  it('takes the colourful part of the art, not its grey majority', () => {
    expect(strongestColor([...px(60, 90, 90, 90), ...px(20, 200, 40, 20)])).toBe('150 31 16')
  })
  it('does not mix two colours into mud', () => {
    expect(strongestColor([...px(30, 20, 40, 200), ...px(20, 200, 40, 20)])).toBe('15 30 150')
  })
  it('gives bright and dark art the same depth', () => {
    expect(strongestColor(px(4, 0, 250, 0))).toBe(strongestColor(px(4, 0, 50, 0)))
  })
  it('copes with black art', () => {
    expect(strongestColor(px(4, 0, 0, 0))).toBe('0 0 0')
  })
})
