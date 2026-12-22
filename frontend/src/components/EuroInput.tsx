import { useEffect, useState } from 'react'

/** A euro amount box that accepts "12,50" or "12.50" and only reports complete numbers (in cents). */
export default function EuroInput({ value, onChange, placeholder }: { value: number | null; onChange: (cents: number | null) => void; placeholder: string }) {
  const [text, setText] = useState(() => euros(value))
  useEffect(() => {
    const parsed = parse(text)
    if (parsed !== value) setText(euros(value))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value])
  return (
    <input inputMode="decimal" value={text} placeholder={placeholder} aria-label={`Value each ${placeholder}`}
           onChange={(e) => {
             setText(e.target.value)
             const parsed = parse(e.target.value)
             if (parsed !== undefined) onChange(parsed)
           }} />
  )
}

const euros = (cents: number | null) => (cents === null ? '' : String(cents / 100).replace('.', ','))

/** null for empty, undefined while the text isn't a number yet. */
function parse(text: string): number | null | undefined {
  const t = text.trim().replace(',', '.')
  if (t === '') return null
  const n = Number(t)
  return isNaN(n) ? undefined : Math.round(n * 100)
}
