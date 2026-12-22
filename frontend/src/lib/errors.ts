/** What went wrong, in words, from anything that was thrown. */
export const errorText = (e: unknown) => (e instanceof Error ? e.message : String(e))
