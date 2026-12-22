/**
 * Camera helpers for the live scanner: the phone's light (torch), which back lens to use, and a "too dark" hint.
 * Only what the browser offers is used: iPhone (WebKit) has torch and zoom on the track, picks lenses by deviceId,
 * and gives a web page no say over HDR.
 */

/** mean brightness (0-255) of the guide area under which the picture is "too dark" */
export const DARK_LEVEL = 55
/** how long it must stay that dark before the hint shows */
export const DARK_MS = 1500

/** Says "too dark" once the guide area has stayed dark for a while, and stops saying it as soon as it isn't. */
export class DarkWatch {
  private since: number | null = null

  push(gray: Uint8Array, now: number): boolean {
    let sum = 0
    for (const v of gray) sum += v
    const dark = gray.length > 0 && sum / gray.length < DARK_LEVEL
    if (!dark) this.since = null
    else this.since ??= now
    return this.since != null && now - this.since >= DARK_MS
  }
}

export interface Lens { id: string; label: string }

/** The back cameras, as the browser names them ("Back Camera", "Back Ultra Wide Camera", …), front ones left out. */
export function backLenses(devices: Pick<MediaDeviceInfo, 'kind' | 'deviceId' | 'label'>[]): Lens[] {
  return devices
    .filter((d) => d.kind === 'videoinput' && d.deviceId && !/front|user|facetime/i.test(d.label))
    .map((d) => ({ id: d.deviceId, label: shortLabel(d.label) }))
}

function shortLabel(label: string) {
  const s = label.replace(/^back\s+/i, '').replace(/\s*camera$/i, '').trim()
  return s ? s[0].toUpperCase() + s.slice(1) : 'Camera'
}

export function hasTorch(track: MediaStreamTrack | undefined): boolean {
  const caps = track?.getCapabilities?.() as (MediaTrackCapabilities & { torch?: boolean }) | undefined
  return !!caps?.torch
}

/** Turns the light on or off; false when the camera refused. */
export async function setTorch(track: MediaStreamTrack, on: boolean): Promise<boolean> {
  try {
    await track.applyConstraints({ advanced: [{ torch: on } as MediaTrackConstraintSet] })
    return true
  } catch {
    return false
  }
}

/** What the camera can do and is doing, for the phone diary (so the next settings are chosen from facts). */
export function describeTrack(track: MediaStreamTrack | undefined): Record<string, unknown> {
  if (!track) return {}
  const caps = track.getCapabilities?.() ?? {}
  const settings = track.getSettings?.() ?? {}
  return { label: track.label, caps, settings }
}

const LENS_KEY = 'fortmox.scan.lens'

export const savedLens = () => { try { return localStorage.getItem(LENS_KEY) } catch { return null } }
export const saveLens = (id: string | null) => {
  try {
    if (id) localStorage.setItem(LENS_KEY, id)
    else localStorage.removeItem(LENS_KEY)
  } catch { /* private mode */ }
}

/** What to ask the browser for: that lens (null: the default back camera), in full HD. */
export const cameraVideo = (lensId: string | null): MediaTrackConstraints => ({
  ...(lensId ? { deviceId: { exact: lensId } } : { facingMode: { ideal: 'environment' } }),
  width: { ideal: 1920 }, height: { ideal: 1080 },
})
