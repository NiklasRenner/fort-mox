/** Side of the tiny copy the colour is read from. */
const SIDE = 24
const HUES = 12

/**
 * The colour a picture is mostly about, as "r g b" for CSS: the strongest hue, made deep enough that text stays
 * readable on it. Null when the browser won't let us read the picture.
 */
export function artColor(image: HTMLImageElement): string | null {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = SIDE
  const context = canvas.getContext('2d', { willReadFrequently: true })
  if (!context) return null
  try {
    context.drawImage(image, 0, 0, SIDE, SIDE)
    return strongestColor(context.getImageData(0, 0, SIDE, SIDE).data)
  } catch {
    return null // a picture from another site
  }
}

/** Averages the pixels of the hue with the most colour in it. `pixels` is r, g, b, a, r, g, ... */
export function strongestColor(pixels: ArrayLike<number>): string {
  // per hue: red, green and blue summed by weight, and the weight; colourful pixels count most, grey ones hardly
  const hues = Array.from({ length: HUES }, () => [0, 0, 0, 0])
  for (let i = 0; i < pixels.length; i += 4) {
    const rgb = [pixels[i], pixels[i + 1], pixels[i + 2]]
    const max = Math.max(...rgb)
    const chroma = max - Math.min(...rgb)
    const weight = chroma + 1
    const sums = hues[Math.floor(hueOf(rgb, max, chroma) * HUES) % HUES]
    rgb.forEach((v, c) => { sums[c] += v * weight })
    sums[3] += weight
  }
  const [r, g, b, weight] = hues.reduce((best, h) => (h[3] > best[3] ? h : best))
  return deepen([r / weight, g / weight, b / weight]).join(' ')
}

/** 0 to 1 round the colour circle; 0 for grey. */
function hueOf([r, g, b]: number[], max: number, chroma: number): number {
  if (chroma === 0) return 0
  const sixth = max === r ? (g - b) / chroma : max === g ? (b - r) / chroma + 2 : (r - g) / chroma + 4
  return ((sixth + 6) % 6) / 6
}

/** The same colour with its brightest channel at 150 of 255, so light and dark art give equally strong gradients. */
function deepen(rgb: number[]): number[] {
  const max = Math.max(...rgb, 1)
  return rgb.map((v) => Math.round((v / max) * 150))
}
