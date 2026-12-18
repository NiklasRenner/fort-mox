import type { CardSummary, ScanFinish, ScanPhoto, ScanSleeve, ScanTags } from '../api/types'

/** The Scan page's current settings: applied to every photo taken until changed. */
export interface ScanSettings {
  card: Pick<CardSummary, 'idProduct' | 'printingId' | 'name' | 'setCode' | 'setName' | 'collectorNumber' | 'imageNormal' | 'imageArtCrop'> | null
  finish: ScanFinish | ''
  sleeve: ScanSleeve
  lighting: string
  notes: string
}

export const DEFAULT_SETTINGS: ScanSettings = { card: null, finish: '', sleeve: 'none', lighting: '', notes: '' }

export const FINISHES = [['', 'Not set'], ['nonfoil', 'Normal'], ['foil', 'Foil'], ['etched', 'Etched']] as const
export const SLEEVES = [['none', 'No sleeve'], ['single', 'Sleeved'], ['double', 'Double']] as const
export const LIGHTING = [['', 'Not set'], ['daylight', 'Daylight'], ['lamp', 'Lamp'], ['flash', 'Flash'], ['dim', 'Dim']] as const

/** The tags a new photo gets from the current settings. The finish only counts when a card is picked. */
export function tagsFrom(s: ScanSettings): ScanTags {
  return {
    idProduct: s.card?.idProduct ?? null,
    printingId: s.card?.printingId ?? null,
    finish: s.card && s.finish ? s.finish : null,
    sleeve: s.sleeve,
    lighting: s.lighting || null,
    notes: s.notes.trim() || null,
  }
}

/** The tags a photo has now, to send back with one change (the update replaces all of them). */
export function tagsOf(p: ScanPhoto): ScanTags {
  return { idProduct: p.idProduct, printingId: p.printingId, finish: p.finish, sleeve: p.sleeve, lighting: p.lighting, notes: p.notes }
}

const FINISH_NAME: Record<ScanFinish, string> = { nonfoil: 'Normal', foil: 'Foil', etched: 'Etched' }
const SLEEVE_NAME: Record<ScanSleeve, string> = { none: 'no sleeve', single: 'sleeved', double: 'double sleeved' }

/** "Lightning Bolt · 2X2 #117 · Foil", or "Not labelled". */
export function cardLabel(p: Pick<ScanPhoto, 'name' | 'setCode' | 'collectorNumber' | 'finish' | 'printingId'>): string {
  if (!p.printingId) return 'Not labelled'
  const parts = [p.name ?? 'Unknown printing']
  if (p.setCode) parts.push(`${p.setCode.toUpperCase()} #${p.collectorNumber ?? '?'}`)
  if (p.finish) parts.push(FINISH_NAME[p.finish])
  return parts.join(' · ')
}

/** "double sleeved, lamp, shiny corner" */
export function conditionsLabel(p: Pick<ScanPhoto, 'sleeve' | 'lighting' | 'notes'>): string {
  return [p.sleeve && SLEEVE_NAME[p.sleeve], p.lighting, p.notes].filter(Boolean).join(', ')
}

const KEY = 'vault.scan.settings'

/** Settings survive a reload (the phone may drop the page while the camera app is open). */
export function loadSettings(storage: Pick<Storage, 'getItem'> | undefined = globalThis.localStorage): ScanSettings {
  try {
    const raw = storage?.getItem(KEY)
    return raw ? { ...DEFAULT_SETTINGS, ...JSON.parse(raw) } : DEFAULT_SETTINGS
  } catch {
    return DEFAULT_SETTINGS
  }
}

export function saveSettings(s: ScanSettings, storage: Pick<Storage, 'setItem'> | undefined = globalThis.localStorage) {
  try { storage?.setItem(KEY, JSON.stringify(s)) } catch { /* private mode */ }
}
