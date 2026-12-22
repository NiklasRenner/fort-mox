import type { ScanCard, ScanFinish } from '../api/types'

/**
 * Pure helpers for the live scanner (components/scan/Camera): where the on-screen guide is in the camera frame, and
 * when the picture inside it is steady enough to capture.
 */

export interface Box { x: number; y: number; w: number; h: number }

/**
 * The guide (in CSS pixels, relative to the viewfinder) as fractions of the camera frame, for a video shown with
 * object-fit: cover in a viewfinder of the given size.
 */
export function guideInFrame(guide: Box, viewW: number, viewH: number, videoW: number, videoH: number): Box {
  const s = Math.max(viewW / videoW, viewH / videoH)
  const ox = (viewW - videoW * s) / 2
  const oy = (viewH - videoH * s) / 2
  return {
    x: (guide.x - ox) / s / videoW,
    y: (guide.y - oy) / s / videoH,
    w: guide.w / s / videoW,
    h: guide.h / s / videoH,
  }
}

export const formatGuide = (g: Box) => [g.x, g.y, g.w, g.h].map((v) => v.toFixed(4)).join(',')

/** Grey levels (0-255) from RGBA pixels. */
export function toGray(rgba: Uint8ClampedArray): Uint8Array {
  const out = new Uint8Array(rgba.length / 4)
  for (let i = 0; i < out.length; i++) out[i] = (rgba[i * 4] * 77 + rgba[i * 4 + 1] * 150 + rgba[i * 4 + 2] * 29) >> 8
  return out
}

/** Mean absolute difference of two equally sized grey images. */
export function meanDiff(a: Uint8Array, b: Uint8Array): number {
  let sum = 0
  for (let i = 0; i < a.length; i++) sum += Math.abs(a[i] - b[i])
  return sum / a.length
}

export function contrast(a: Uint8Array): number {
  let sum = 0, sq = 0
  for (const v of a) { sum += v; sq += v * v }
  const mean = sum / a.length
  return Math.sqrt(Math.max(0, sq / a.length - mean * mean))
}

/** Averages blocks of size x size pixels: a blurred, smaller copy that ignores fine detail and noise. */
export function pool(a: Uint8Array, w: number, h: number, size: number): Uint8Array {
  const pw = Math.floor(w / size), ph = Math.floor(h / size)
  const out = new Uint8Array(pw * ph)
  for (let y = 0; y < ph; y++) {
    for (let x = 0; x < pw; x++) {
      let sum = 0
      for (let dy = 0; dy < size; dy++) for (let dx = 0; dx < size; dx++) sum += a[(y * size + dy) * w + x * size + dx]
      out[y * pw + x] = sum / (size * size)
    }
  }
  return out
}

/**
 * moving: the picture changes; steady: holding still, counting; capture: take the shot now (once);
 * waiting: shot taken, waiting for the next card; empty: nothing to read in the guide (flat, no contrast).
 */
export type Phase = 'moving' | 'steady' | 'capture' | 'waiting' | 'empty'

export interface SteadyOptions {
  /** frame-to-frame change, relative to how much detail is in the guide, below which it counts as still */
  stillRel: number
  /** change from the last shot above which something new is in the guide */
  changeDiff: number
  /** how long it must stay still */
  stillMs: number
  /** below this spread of grey levels the guide is taken to be empty */
  minContrast: number
  /** change from the last card above which it has clearly left the guide (taken away or swapped) */
  awayDiff: number
  /**
   * after a shot, frame-to-frame motion (relative, like stillRel) above which a card is being swapped, even if the
   * next one looks the same (a second Swamp): the next steady moment is shot again
   */
  swapMotion: number
}

export const STEADY_DEFAULTS: SteadyOptions = { stillRel: 0.25, changeDiff: 18, stillMs: 400, minContrast: 14, awayDiff: 30, swapMotion: 0.4 }

/**
 * Feed it small grey samples of the guide area (48 x 66), a few per second; it says when to capture.
 * Samples are blurred first, so a card held in a slightly shaky hand still counts as still. It can't tell a card from
 * the table (a dark full-art card looks much like a dark cloth): the PC decides that. When the PC finds no card in a
 * shot, call retry(): the next steady moment is tried again instead of waiting for the picture to change.
 */
export class SteadyDetector {
  private prev: Uint8Array | null = null
  private shot: Uint8Array | null = null
  /** the last shot that had a card in it, and whether the guide has clearly shown something else since */
  private card: Uint8Array | null = null
  private left = true
  private stillSince: number | null = null
  private readonly o: SteadyOptions
  /** the last frame-to-frame change, relative (for a debug readout) */
  motion = 0

  private readonly w: number
  private readonly h: number

  constructor(options: Partial<SteadyOptions> = {}, w = 48, h = 66) {
    this.o = { ...STEADY_DEFAULTS, ...options }
    this.w = w
    this.h = h
  }

  push(raw: Uint8Array, now: number): Phase {
    const sample = raw.length === this.w * this.h ? pool(raw, this.w, this.h, 2) : raw
    const prev = this.prev
    this.prev = sample
    if (this.card && !this.left && (contrast(sample) < this.o.minContrast || meanDiff(sample, this.card) >= this.o.awayDiff))
      this.left = true
    const c = contrast(sample)
    if (this.shot) {
      const swapping = prev != null && c >= this.o.minContrast && meanDiff(sample, prev) / c >= this.o.swapMotion
      if (meanDiff(sample, this.shot) < this.o.changeDiff && !swapping) return 'waiting'
      this.shot = null
      this.stillSince = null
    }
    if (c < this.o.minContrast) {
      this.stillSince = null
      return 'empty'
    }
    this.motion = prev ? meanDiff(sample, prev) / c : 1
    if (this.motion >= this.o.stillRel) {
      this.stillSince = null
      return 'moving'
    }
    this.stillSince ??= now
    if (now - this.stillSince < this.o.stillMs) return 'steady'
    this.shot = sample
    return 'capture'
  }

  /** A shot was taken by hand: wait for the next card as after an automatic one. */
  captured(raw: Uint8Array) {
    this.shot = raw.length === this.w * this.h ? pool(raw, this.w, this.h, 2) : raw
  }

  /**
   * The last shot had a card in it. Returns whether the card had clearly left the guide since the card before
   * (taken away or swapped for another): if not, the same card may just have been nudged and read twice.
   */
  cardSeen(): boolean {
    const left = this.left
    this.card = this.shot
    this.left = false
    return left
  }

  /** The last shot showed no card: shoot again at the next steady moment, even if nothing changed. */
  retry() {
    this.shot = null
    this.stillSince = null
  }

  reset() {
    this.prev = this.shot = this.card = null
    this.left = true
    this.stillSince = null
  }
}

export const FINISH_LABEL: Record<ScanFinish, string> = { nonfoil: 'Normal', foil: 'Foil', etched: 'Etched' }

/** The finishes a printing comes in, in a fixed order. Unknown: normal and foil. */
export function finishesOf(card: Pick<ScanCard, 'finishes'> | null | undefined): ScanFinish[] {
  const known = (card?.finishes ?? '').split(',').map((f) => f.trim())
  const list = (['nonfoil', 'foil', 'etched'] as const).filter((f) => known.includes(f))
  return list.length ? list : ['nonfoil', 'foil']
}

/** where the live scanner keeps the sleeve tag for its photos (test data), per device */
export const SLEEVE_KEY = 'vault.scan.live.sleeve'
