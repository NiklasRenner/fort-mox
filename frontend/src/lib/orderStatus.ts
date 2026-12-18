import type { OrderStatus } from '../api/types'

export const orderStatusLabel: Record<OrderStatus, string> = {
  REFUNDED: 'Refunded',
  NOT_RECEIVED: 'Never received',
}
