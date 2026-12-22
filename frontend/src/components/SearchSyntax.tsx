import { useQuery } from '@tanstack/react-query'
import { api } from '../api/client'

/** The search box's query language (backend: catalog/CardQuery.java). Keep the two in step. */
const SEARCH_SYNTAX: [prefix: string, what: string, example: string][] = [
  ['(none) or n:', 'Name contains', 'lightning bolt'],
  ['t:', 'Type line contains', 't:"legendary goblin"'],
  ['o:', 'Rules text contains (also oracle: or d:)', 'o:"draw a card"'],
  ['mv:', 'Mana value: exact, or a range with either end left out (also m: or cmc:)', 'mv:2-4'],
  ['c:', 'Colours include (c=: exactly, c<=: at most; c:c colourless, c:m multicoloured)', 'c:rg'],
  ['i:', 'Commander colour identity fits in these colours, colourless cards included (i= exactly, i>= at least)', 'i:wub otag:ramp'],
  ['s:', 'Set: a set code finds just that set, anything else the sets with a word in their name starting so', 's:kaladesh'],
  ['s=', 'Exactly the set with that name (or code)', 's=kaladesh'],
  ['r:', 'Rarity: c, u, r, m, s, b or the full word', 'r:mythic'],
  ['p:', 'Value in euro, as a range: p:-1 is up to 1 €, p:50- is 50 € and up', 'p:1-10'],
  ['y:', 'Release year, or a range of years', 'y:2010-2015'],
  ['is:owned', 'In your collection (the Owned switch adds it for you); !is:owned for cards you lack', '!is:owned l:edh'],
  ['is:ownedcard', 'You own the card in some printing, maybe not this one; !is:ownedcard for cards you have in no printing', '!is:ownedcard f:edh'],
  ['own:', 'Copies of this listing you own (own:0 none)', 'own>=4'],
  ['deck:', 'In that deck (its name or id), commander and main board, each card shown in the deck\'s printing', 'deck:kefka !is:ownedcard'],
  ['otag:', 'What the card does, from Scryfall Tagger (labels below); also tag:', 'otag:removal c:b'],
  ['f:  l:  legal:', 'Legal in a format: standard, pioneer, modern, legacy, vintage, commander (edh), duel (Duel Commander, also dc), pauper', 'f:edh otag:ramp'],
  ['banned:  restricted:', 'Banned (or restricted) in a format; restricted:duel finds the banned commanders of Duel', 'banned:modern'],
  ['is:gamechanger', 'On the Commander Game Changers list (is:gc for short)', 'f:edh !is:gc'],
  ['!', 'Not: leave out matches of a term or a group', '!t:creature'],
  ['or  |', 'Either side matches', 't:goblin | t:elf'],
  ['and  &', 'Both match (same as side by side)', 'c:r & t:dragon'],
  ['( )', 'Group terms', 'c:r (t:goblin or t:dragon)'],
]

/** A short reference; clicking an example searches for it. */
export default function SearchSyntax({ onPick }: { onPick: (q: string) => void }) {
  const tags = useQuery({ queryKey: ['card-tags'], queryFn: api.cardTags, staleTime: 3_600_000 })
  const known = (tags.data ?? []).filter((t) => t.cards > 0)
  return (
    <section className="panel syntax" aria-label="Search syntax">
      <p className="muted small">
        Terms side by side must all match, e.g. <code>t:creature c:g mv&lt;=3 o:trample</code>. Use quotes for phrases. mv:, p:, y: and own: also take &lt; &lt;= &gt; &gt;= = !=, e.g. <code>mv&lt;=2</code>.
      </p>
      <table>
        <tbody>
          {SEARCH_SYNTAX.map(([prefix, what, example]) => (
            <tr key={prefix}>
              <td><code>{prefix}</code></td>
              <td>{what}</td>
              <td><button type="button" className="pick" onClick={() => onPick(example)}>{example}</button></td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="muted small">
        otag: labels{known.length === 0 && ' (downloaded from Scryfall in the background; none yet)'}:{' '}
        {known.map((t, i) => (
          <span key={t.name}>
            {i > 0 && ' · '}
            <button type="button" className="pick" title={`${t.cards.toLocaleString('da-DK')} cards`} onClick={() => onPick(`otag:${t.name}`)}>{t.name}</button>
          </span>
        ))}
      </p>
    </section>
  )
}
