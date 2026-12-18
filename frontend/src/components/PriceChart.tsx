import { useMemo } from 'react'
import {
  Area, CartesianGrid, ComposedChart, Line, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts'
import { money, shortDate } from '../lib/format'

export interface SeriesPoint {
  date: string
  value: number | null
  estimated: boolean
}

interface Props {
  points: SeriesPoint[]
  /** Optional horizontal line, e.g. what you paid. */
  reference?: { value: number; label: string } | null
  height?: number
  color?: string
}

/**
 * Line chart where real data points are solid and interpolated gaps are dashed, so you can always
 * tell measured prices from estimated ones.
 */
export default function PriceChart({ points, reference, height = 280, color = 'var(--gold)' }: Props) {
  const data = useMemo(() => points.map((p, i) => {
    const prevEst = points[i - 1]?.estimated
    const nextEst = points[i + 1]?.estimated
    const v = p.value === null ? null : p.value / 100
    return {
      date: p.date,
      estimated: p.estimated,
      real: p.estimated ? null : v,
      // the dashed segment includes the real points on either side so it connects
      est: p.estimated || prevEst || nextEst ? v : null,
      area: v,
    }
  }), [points])

  // Make sure the "you paid" line is inside the visible range.
  const domain = useMemo(() => {
    const vals = points.map((p) => p.value).filter((v): v is number => v !== null)
    if (reference) vals.push(reference.value)
    if (vals.length === 0) return ['auto', 'auto'] as const
    const min = Math.min(...vals) / 100, max = Math.max(...vals) / 100
    const pad = Math.max((max - min) * 0.08, max * 0.02, 0.01)
    // round outwards to a "nice" step so the axis reads 16.000 / 16.500 rather than 15.738 / 16.288
    const step = 10 ** Math.floor(Math.log10(max - min + 2 * pad)) / 2
    return [Math.max(0, Math.floor((min - pad) / step) * step), Math.ceil((max + pad) / step) * step] as const
  }, [points, reference])
  const realCount = points.filter((p) => !p.estimated).length

  if (points.length === 0) return <div className="chart-empty">No price history yet</div>

  const gradientId = `g-${color.replace(/[^a-z0-9]/gi, '')}`
  return (
    <div className="chart" style={{ height }}>
      <ResponsiveContainer width="100%" height="100%">
        <ComposedChart data={data} margin={{ top: 10, right: 12, bottom: 0, left: 0 }}>
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={color} stopOpacity={0.18} />
              <stop offset="100%" stopColor={color} stopOpacity={0} />
            </linearGradient>
          </defs>
          <CartesianGrid stroke="var(--line)" vertical={false} />
          <XAxis dataKey="date" tickFormatter={shortDate} stroke="var(--muted)" tickLine={false} axisLine={false}
                 minTickGap={40} fontSize={11} fontFamily="var(--mono)" />
          <YAxis stroke="var(--muted)" tickLine={false} axisLine={false} fontSize={11} fontFamily="var(--mono)" width={64}
                 tickFormatter={(v: number) => money(Math.round(v * 100), { short: true })} domain={domain as [number, number]} />
          <Tooltip
            contentStyle={{ background: 'var(--panel-2)', border: '1px solid var(--line-strong)', borderRadius: 4, fontFamily: 'var(--mono)', fontSize: 13 }}
            labelFormatter={(l) => shortDate(String(l))}
            formatter={(value, _name, item) => {
              const est = (item?.payload as { estimated?: boolean })?.estimated
              return [`${money(Math.round(Number(value) * 100))}${est ? '  (estimated)' : ''}`, 'Price']
            }}
          />
          <Area type="monotone" dataKey="area" stroke="none" fill={`url(#${gradientId})`} isAnimationActive={false} />
          <Line type="monotone" dataKey="real" stroke={color} strokeWidth={2} connectNulls={false}
                dot={realCount <= 40 ? { r: 2.5, fill: color, strokeWidth: 0 } : false}
                isAnimationActive={false} tooltipType="none" />
          <Line type="monotone" dataKey="est" stroke={color} strokeWidth={2} strokeDasharray="4 4" strokeOpacity={0.6}
                dot={false} connectNulls={false} isAnimationActive={false} legendType="none" tooltipType="none" />
          {reference && (
            <ReferenceLine y={reference.value / 100} stroke="var(--muted)" strokeDasharray="2 4"
                           label={{ value: reference.label, fill: 'var(--muted)', fontSize: 12, position: 'insideTopLeft' }} />
          )}
        </ComposedChart>
      </ResponsiveContainer>
    </div>
  )
}
