export interface Account {
  id: string
  ownerId: string
  accountNumber: string
  currency: string
  balance: number
  status: string
  createdAt: string
}

export interface Transfer {
  id: string
  fromAccountId: string
  toAccountId: string
  amount: number
  status: string
  failureCode: string | null
  createdAt: string
  updatedAt: string
}

export interface TransferPage {
  content: Transfer[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}
