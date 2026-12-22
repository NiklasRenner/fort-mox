/**
 * The scanner's sound. A phone only lets a page play sound after a tap, so the tap that opens the scanner (Start or
 * Continue on the Scan page) switches it on here, and the scanner page uses the same context.
 */
let ctx: AudioContext | null = null

export function unlockScanAudio(): AudioContext | null {
  try {
    ctx ??= new AudioContext()
    void ctx.resume()
  } catch { /* no sound then */ }
  return ctx
}

/** capture: a card was seen and is being read. good: sure. check: probably, have a look. bad: not recognised. */
export type Sound = 'capture' | 'good' | 'check' | 'bad'

/**
 * Each sound is a few notes: [frequency, start, length] in Hz / seconds. The failure buzz is low, rough and longer
 * so it stands out: that card needs scanning again.
 */
const SOUNDS: Record<Sound, { wave: OscillatorType; volume: number; notes: [number, number, number][] }> = {
  capture: { wave: 'sine', volume: 0.08, notes: [[1500, 0, 0.04]] },
  good: { wave: 'sine', volume: 0.15, notes: [[988, 0, 0.09], [1319, 0.09, 0.14]] },
  check: { wave: 'triangle', volume: 0.18, notes: [[740, 0, 0.1], [740, 0.16, 0.1]] },
  bad: { wave: 'sawtooth', volume: 0.12, notes: [[330, 0, 0.16], [247, 0.16, 0.16], [185, 0.32, 0.3]] },
}

/** Plays one of the scanner's sounds, if a tap has switched sound on. */
export function playSound(kind: Sound) {
  if (!ctx) return
  const { wave, volume, notes } = SOUNDS[kind]
  const t0 = ctx.currentTime
  for (const [f, at, len] of notes) {
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = wave
    osc.frequency.value = f
    gain.gain.setValueAtTime(volume, t0 + at)
    gain.gain.exponentialRampToValueAtTime(0.001, t0 + at + len)
    osc.connect(gain).connect(ctx.destination)
    osc.start(t0 + at)
    osc.stop(t0 + at + len + 0.01)
  }
}
