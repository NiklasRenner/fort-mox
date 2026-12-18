import type { InputHTMLAttributes, Ref } from 'react'
import { useUrlSyncedInput } from '../lib/useUrlSyncedInput'

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'> & {
  /** The stored value (usually from the URL). */
  value: string
  /** Called with the trimmed text once typing pauses. */
  onCommit: (value: string) => void
  delayMs?: number
  /** Optional clean-up applied to every keystroke, e.g. digits only. */
  clean?: (text: string) => string
  ref?: Ref<HTMLInputElement>
}

/**
 * A text input that keeps what you type locally and only then hands it on. Use it for any box whose value
 * lives in the URL: binding such a box straight to the URL can drop letters while the router catches up.
 */
export default function SyncedInput({ value, onCommit, delayMs = 300, clean, ref, ...rest }: Props) {
  const [draft, setDraft] = useUrlSyncedInput(value, onCommit, delayMs)
  return <input ref={ref} {...rest} value={draft} onChange={(e) => setDraft(clean ? clean(e.target.value) : e.target.value)} />
}
