import { describe, expect, it } from 'vitest'
import { backLenses, DARK_MS, DarkWatch } from './camera'

const frame = (level: number) => new Uint8Array(48 * 66).fill(level)

describe('DarkWatch', () => {
  it('says dark only after it stayed dark for a while', () => {
    const w = new DarkWatch()
    expect(w.push(frame(30), 0)).toBe(false)
    expect(w.push(frame(30), DARK_MS - 1)).toBe(false)
    expect(w.push(frame(30), DARK_MS)).toBe(true)
  })
  it('stops at once when it gets lighter, and starts the wait again', () => {
    const w = new DarkWatch()
    w.push(frame(30), 0)
    expect(w.push(frame(30), DARK_MS)).toBe(true)
    expect(w.push(frame(120), DARK_MS + 100)).toBe(false)
    expect(w.push(frame(30), DARK_MS + 200)).toBe(false)
  })
})

describe('backLenses', () => {
  it('keeps the back cameras with short names', () => {
    const d = (deviceId: string, label: string, kind = 'videoinput') => ({ deviceId, label, kind: kind as MediaDeviceKind })
    expect(backLenses([
      d('a', 'Front Camera'), d('b', 'Back Camera'), d('c', 'Back Ultra Wide Camera'),
      d('m', 'iPhone Microphone', 'audioinput'), d('', 'Back Telephoto Camera'),
    ])).toEqual([{ id: 'b', label: 'Camera' }, { id: 'c', label: 'Ultra Wide' }])
  })
})
