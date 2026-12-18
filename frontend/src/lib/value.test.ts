import { describe, expect, it } from 'vitest'
import { copyValue, copyValuePrev } from './value'

describe('copyValue', () => {
  it('uses the copy’s own finish, else the other one', () => {
    expect(copyValue({ value: 100, valueFoil: 500 }, false)).toBe(100)
    expect(copyValue({ value: 100, valueFoil: 500 }, true)).toBe(500)
    expect(copyValue({ value: null, valueFoil: 500 }, false)).toBe(500)
    expect(copyValue({ value: 100, valueFoil: null }, true)).toBe(100)
    expect(copyValue({ value: null, valueFoil: null }, true)).toBeNull()
  })
  it('reads the previous values for the change', () => {
    expect(copyValuePrev({ value: 1, valueFoil: 2, valuePrev: 10, valueFoilPrev: 20 }, true)).toBe(20)
  })
})
