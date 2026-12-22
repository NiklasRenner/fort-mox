/** Frees a canvas's pixels now (iPhone Safari otherwise keeps them until it gets round to it). */
export function releaseCanvas(c: HTMLCanvasElement) {
  c.width = 0
  c.height = 0
}

/** A smaller copy, its longer side at most this many pixels. */
export function shrink(c: HTMLCanvasElement, side: number): HTMLCanvasElement {
  const k = Math.min(1, side / Math.max(c.width, c.height))
  const out = document.createElement('canvas')
  out.width = Math.round(c.width * k)
  out.height = Math.round(c.height * k)
  out.getContext('2d')?.drawImage(c, 0, 0, out.width, out.height)
  return out
}

export function toJpeg(c: HTMLCanvasElement, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) =>
    c.toBlob((b) => (b ? resolve(b) : reject(new Error('No picture'))), 'image/jpeg', quality))
}
