import { Link, type LinkProps } from 'react-router'

/**
 * The one button. primary: the main action of a screen (use one per screen); secondary: everything else;
 * ghost: low-emphasis actions next to others (Cancel, Clear, Remove). sm is for dense places such as list rows; lg for the one big touch target of a phone screen (Scan).
 */
export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger'
export type ButtonSize = 'md' | 'sm' | 'lg'

interface Style { variant?: ButtonVariant; size?: ButtonSize; /** toggled on (a filter that is open or set) */ active?: boolean }

function buttonClass({ variant = 'secondary', size = 'md', active }: Style, extra = '') {
  return ['btn', variant !== 'secondary' && variant, size === 'sm' && 'small', size === 'lg' && 'large', active && 'on', extra].filter(Boolean).join(' ')
}

export function Button({ variant, size, active, className, type = 'button', ...rest }:
  Style & React.ButtonHTMLAttributes<HTMLButtonElement>) {
  return <button type={type} className={buttonClass({ variant, size, active }, className)} {...rest} />
}

/** A link that looks like a button (navigation, not an action). */
export function ButtonLink({ variant, size, className, ...rest }: Style & LinkProps) {
  return <Link className={buttonClass({ variant, size }, className)} {...rest} />
}
