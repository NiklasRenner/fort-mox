import { describe, expect, it } from 'vitest'
import type { ScanPhoto } from '../api/types'
import { DEFAULT_SETTINGS, cardLabel, conditionsLabel, loadSettings, saveSettings, tagsFrom } from './scanLabel'

const bolt = { idProduct: 7, printingId: 'abc', name: 'Lightning Bolt', setCode: '2x2', setName: 'Double Masters 2022',
  collectorNumber: '117', imageNormal: null, imageArtCrop: null }

describe('tagsFrom', () => {
  it('takes card, finish and conditions', () => {
    expect(tagsFrom({ card: bolt, finish: 'foil', sleeve: 'double', lighting: 'lamp', notes: ' glare ' }))
      .toEqual({ idProduct: 7, printingId: 'abc', finish: 'foil', sleeve: 'double', lighting: 'lamp', notes: 'glare' })
  })
  it('drops the finish when no card is picked', () => {
    expect(tagsFrom({ ...DEFAULT_SETTINGS, finish: 'foil' }))
      .toEqual({ idProduct: null, printingId: null, finish: null, sleeve: 'none', lighting: null, notes: null })
  })
})

describe('labels', () => {
  const photo = { name: 'Lightning Bolt', setCode: '2x2', collectorNumber: '117', finish: 'foil', printingId: 'abc',
    sleeve: 'double', lighting: 'lamp', notes: 'glare' } as ScanPhoto
  it('names the card', () => expect(cardLabel(photo)).toBe('Lightning Bolt · 2X2 #117 · Foil'))
  it('says when unlabelled', () => expect(cardLabel({ ...photo, printingId: null })).toBe('Not labelled'))
  it('lists conditions', () => expect(conditionsLabel(photo)).toBe('double sleeved, lamp, glare'))
})

describe('settings storage', () => {
  it('round trips and survives junk', () => {
    const store = new Map<string, string>()
    const storage = { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => { store.set(k, v) } }
    saveSettings({ ...DEFAULT_SETTINGS, card: bolt, sleeve: 'single' }, storage)
    expect(loadSettings(storage).card?.name).toBe('Lightning Bolt')
    store.set('vault.scan.settings', '{nope')
    expect(loadSettings(storage)).toEqual(DEFAULT_SETTINGS)
  })
})
