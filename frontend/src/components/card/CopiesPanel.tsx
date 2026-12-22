import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../../api/client'
import type { CardDetail, CollectionItem, OrderLine } from '../../api/types'
import { CloseIcon } from '../icons'
import { ErrorBox } from '../Loading'
import { Badge, Button, Panel } from '../ui'
import { date, isoDay, money, moneyDelta, trendClass } from '../../lib/format'
import { finishesOf } from '../../lib/listings'
import { orderStatusLabel } from '../../lib/orderStatus'
import { copyValue } from '../../lib/value'

/** Cardmarket's condition grades, best first. */
const CONDITIONS = ['MT', 'NM', 'EX', 'GD', 'LP', 'PL', 'PO']

/**
 * Your copies of this card: what you own now (with today's value and a link to the order it came from), order lines
 * for it that aren't in the collection, and a way to add a copy by hand. A table with an add row; on a phone a list
 * with an add sheet.
 */
export default function CopiesPanel({ detail, phone }: { detail: CardDetail; phone: boolean }) {
  const qc = useQueryClient()
  const { card, owned, purchases } = detail
  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['card', card.idProduct] })
    qc.invalidateQueries({ queryKey: ['collection'] })
  }
  const form = useCopyForm(detail, refresh)
  const [sheet, setSheet] = useState(false)
  const remove = useMutation({ mutationFn: (id: number) => api.deleteItem(id), onSuccess: refresh })
  const total = owned.reduce((s, o) => s + o.quantity, 0)
  const list: CopiesProps = {
    detail, form, refresh, onRemove: (id) => remove.mutate(id),
    // Order lines for this card with no copy in the collection (refunded, never added, or removed later)
    elsewhere: purchases.filter((p) => !owned.some((o) => o.sourceOrderLine === p.id)),
  }
  return (
    <Panel title="Your copies" count={total > 0 ? total : undefined} id="copies"
           actions={phone && <Button size="sm" variant="primary" onClick={() => setSheet(true)}>+ Add a copy</Button>}>
      {phone ? <CopyList {...list} /> : <CopyTable {...list} />}
      {phone && sheet && <AddCopySheet form={form} onClose={() => setSheet(false)} />}
    </Panel>
  )
}

interface CopiesProps {
  detail: CardDetail
  elsewhere: OrderLine[]
  form: CopyForm
  onRemove: (itemId: number) => void
  refresh: () => void
}

/** The copy being added by hand: its fields, and saving it. */
function useCopyForm({ card, details }: CardDetail, refresh: () => void) {
  const finishes = finishesOf(card, details.finishes)
  const [quantity, setQuantity] = useState(1)
  const [foil, setFoil] = useState(!finishes.normal)
  const [condition, setCondition] = useState('EX')
  const [acquiredOn, setAcquiredOn] = useState(() => isoDay())
  const [price, setPrice] = useState('')
  const cents = Math.round(parseFloat(price.replace(',', '.')) * 100)
  const unitPriceCents = price && Number.isFinite(cents) ? cents : null
  const add = useMutation({
    mutationFn: () => api.addItem({
      idProduct: card.idProduct, quantity, foil, condition, acquiredOn, unitPriceCents,
    }),
    onSuccess: () => { setPrice(''); setQuantity(1); refresh() },
  })
  return {
    finishes, quantity, setQuantity, foil, setFoil, condition, setCondition, acquiredOn, setAcquiredOn, price, setPrice,
    unitPriceCents, add,
  }
}
type CopyForm = ReturnType<typeof useCopyForm>

type SelectProps = Omit<React.SelectHTMLAttributes<HTMLSelectElement>, 'form'> & { copy: CopyForm; form?: string }

function FinishSelect({ copy, ...rest }: SelectProps) {
  return (
    <select {...rest} value={copy.foil ? 'foil' : 'normal'} onChange={(e) => copy.setFoil(e.target.value === 'foil')}>
      {copy.finishes.normal && <option value="normal">Normal</option>}
      {copy.finishes.foil && <option value="foil">Foil</option>}
    </select>
  )
}

function ConditionSelect({ copy, ...rest }: SelectProps) {
  return (
    <select {...rest} value={copy.condition} onChange={(e) => copy.setCondition(e.target.value)}>
      {CONDITIONS.map((c) => <option key={c} value={c}>{c}</option>)}
    </select>
  )
}

/** The order line a copy came from; none for one added by hand. */
const lineOf = (item: CollectionItem, purchases: OrderLine[]) =>
  item.sourceOrderLine !== null ? purchases.find((p) => p.id === item.sourceOrderLine) : undefined

function CopyList({ detail: { card, owned, purchases }, elsewhere, onRemove }: CopiesProps) {
  return (
    <>
      {owned.length === 0 && elsewhere.length === 0 && <p className="muted small">You have no copies of this printing.</p>}
      <ul className="copy-list">
        {owned.map((o) => {
          const line = lineOf(o, purchases)
          const delta = changeSince(copyValue(card, o.foil), o.unitPriceCents)
          return (
            <li key={o.id}>
              <div className="copy-main">
                <span><span className="num">{o.quantity}×</span> {o.foil ? <span className="foil-text">Foil</span> : 'Normal'} · {o.condition}</span>
                <span className="num">{money(o.unitPriceCents)}{delta !== null && <span className={`copy-delta ${trendClass(delta)}`}> {moneyDelta(delta)}</span>}</span>
              </div>
              <div className="copy-sub">
                {line ? <Link to={`/settings/orders/${line.orderId}`}>{date(o.acquiredOn)} ↗</Link>
                  : <span>{date(o.acquiredOn)} · by hand</span>}
                <button type="button" className="link-btn" onClick={() => onRemove(o.id)}>Remove</button>
              </div>
            </li>
          )
        })}
        {elsewhere.map((p) => (
          <li key={`p${p.id}`} className="elsewhere">
            <div className="copy-main">
              <span><span className="num">{p.quantity}×</span> {p.foil ? 'Foil' : 'Normal'} · {p.condition ?? '–'}</span>
              <span className="num">{money(p.unitPriceCents)}</span>
            </div>
            <div className="copy-sub">
              <Link to={`/settings/orders/${p.orderId}`}>{date(p.purchasedAt)} ↗</Link>
              <Badge tone={p.orderStatus ? 'accent' : 'neutral'}>{whyNotOwned(p)}</Badge>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}

function AddCopySheet({ form, onClose }: { form: CopyForm; onClose: () => void }) {
  const { quantity, add } = form
  return (
    <>
      <button type="button" className="sheet-backdrop" aria-label="Close" onClick={onClose} />
      <form className="card-sheet" aria-label="Add a copy"
            onSubmit={(e) => { e.preventDefault(); add.mutate(undefined, { onSuccess: onClose }) }}>
        <span className="sheet-grip" aria-hidden />
        <button type="button" className="sheet-x" aria-label="Close" title="Close" onClick={onClose}><CloseIcon /></button>
        <h2>Add a copy</h2>
        <div className="sheet-fields">
          <label>Quantity<input type="number" min={1} value={quantity} onChange={(e) => form.setQuantity(Number(e.target.value))} /></label>
          <label>Finish<FinishSelect copy={form} /></label>
          <label>Condition<ConditionSelect copy={form} /></label>
          <label>Acquired<input type="date" required value={form.acquiredOn} max={isoDay()} onChange={(e) => form.setAcquiredOn(e.target.value)} /></label>
          <label className="wide">Paid each (optional)
            <input value={form.price} onChange={(e) => form.setPrice(e.target.value)} placeholder="€" inputMode="decimal" />
          </label>
        </div>
        <Button type="submit" variant="primary" size="lg" disabled={add.isPending}>Add {quantity > 1 ? `${quantity} copies` : 'copy'}</Button>
        {add.error && <ErrorBox error={add.error} />}
      </form>
    </>
  )
}

function CopyTable({ detail: { card, owned, purchases }, elsewhere, form, onRemove, refresh }: CopiesProps) {
  const { add } = form
  const change = useMutation({
    mutationFn: (p: { id: number; quantity: number; condition: string | null; note: string | null }) => api.updateItem(p.id, p),
    onSuccess: refresh,
  })
  return (
    <>
      {/* The add row's inputs live in the table; a form can't wrap a table row, so they join this form by id. */}
      <form id="add-copy" hidden onSubmit={(e) => { e.preventDefault(); add.mutate() }} />
      <div className="table-scroll">
        <table className="table compact copies">
          <thead><tr><th>Qty</th><th>Finish</th><th>Cond.</th><th>Acquired</th><th className="num">Paid each</th>
            <th className="num" title="Today's price minus what you paid, per copy">Change</th><th /></tr></thead>
          <tbody>
            {owned.map((o) => {
              const line = lineOf(o, purchases)
              return (
                <tr key={o.id}>
                  <td>
                    <input type="number" min={1} className="qty-input" aria-label="Quantity" defaultValue={o.quantity}
                           onBlur={(e) => {
                             const q = Number(e.target.value)
                             if (q >= 1 && q !== o.quantity) change.mutate({ id: o.id, quantity: q, condition: o.condition, note: o.note })
                           }} />
                  </td>
                  <td>{o.foil ? 'Foil' : 'Normal'}</td>
                  <td>{o.condition}</td>
                  <td>{line ? <Link to={`/settings/orders/${line.orderId}`} title="Open the Cardmarket order">{date(o.acquiredOn)} ↗</Link>
                    : <span title={o.sourceOrderLine ? 'From a Cardmarket order' : 'Added by hand'}>{date(o.acquiredOn)}</span>}</td>
                  <td className="num">{money(o.unitPriceCents)}</td>
                  <ChangeCell now={copyValue(card, o.foil)} paid={o.unitPriceCents} />
                  <td className="actions"><Button className="row-action" onClick={() => onRemove(o.id)} title="Remove from collection">Remove</Button></td>
                </tr>
              )
            })}
          </tbody>
          {elsewhere.length > 0 && (
            <tbody className="elsewhere">
              <tr className="group-row"><td colSpan={7}>Bought, but not in your collection</td></tr>
              {elsewhere.map((p) => (
                <tr key={p.id}>
                  <td>{p.quantity}</td>
                  <td>{p.foil ? 'Foil' : 'Normal'}</td>
                  <td>{p.condition ?? '–'}</td>
                  <td><Link to={`/settings/orders/${p.orderId}`} title="Open the Cardmarket order">{date(p.purchasedAt)} ↗</Link></td>
                  <td className="num">{money(p.unitPriceCents)}</td>
                  <ChangeCell now={copyValue(card, p.foil)} paid={p.unitPriceCents} />
                  <td className="actions"><Badge tone={p.orderStatus ? 'accent' : 'neutral'}>{whyNotOwned(p)}</Badge></td>
                </tr>
              ))}
            </tbody>
          )}
          <tfoot>
            <tr className="add-row">
              <td><input form="add-copy" type="number" min={1} value={form.quantity} onChange={(e) => form.setQuantity(Number(e.target.value))} className="qty-input" aria-label="Quantity to add" /></td>
              <td><FinishSelect copy={form} form="add-copy" aria-label="Finish" /></td>
              <td><ConditionSelect copy={form} form="add-copy" aria-label="Condition" /></td>
              <td><input form="add-copy" type="date" required value={form.acquiredOn} max={isoDay()} onChange={(e) => form.setAcquiredOn(e.target.value)} aria-label="Acquired" /></td>
              <td className="num"><input form="add-copy" className="money-input" value={form.price} onChange={(e) => form.setPrice(e.target.value)}
                                         placeholder="€" title="Paid each (optional)" aria-label="Paid each (optional)" inputMode="decimal" /></td>
              <ChangeCell now={copyValue(card, form.foil)} paid={form.unitPriceCents} />
              <td className="actions"><Button form="add-copy" type="submit" variant="primary" className="row-action" disabled={add.isPending}>Add</Button></td>
            </tr>
          </tfoot>
        </table>
      </div>
      {add.error && <ErrorBox error={add.error} />}
    </>
  )
}

const changeSince = (now: number | null, paid: number | null) => (now !== null && paid !== null ? now - paid : null)

/** How much a copy has gained or lost against what you paid; today's price is in the tooltip. */
function ChangeCell({ now, paid }: { now: number | null; paid: number | null }) {
  const delta = now !== null && paid !== null ? now - paid : null
  return (
    <td className={`num ${trendClass(delta)}`} title={`Now ${money(now)} each`}>
      {delta === null ? <span className="muted">–</span> : moneyDelta(delta)}
    </td>
  )
}

function whyNotOwned(p: OrderLine) {
  if (p.orderStatus) return orderStatusLabel[p.orderStatus]
  if (p.collectionStatus === 'DECLINED') return 'Not added'
  if (p.collectionStatus === 'ADDED') return 'Removed'
  return 'Not decided'
}
