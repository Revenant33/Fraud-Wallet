const paths = {
  grid: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  wallet: 'M20 8V5a2 2 0 0 0-2-2H6a3 3 0 0 0-3 3v12a3 3 0 0 0 3 3h13a2 2 0 0 0 2-2v-3 M3 6a3 3 0 0 0 3 3h14a1 1 0 0 1 1 1v6h-5a3 3 0 0 1 0-6h5 M16 13h.01',
  arrows: 'M4 7h15 M15 3l4 4-4 4 M20 17H5 M9 13l-4 4 4 4',
  clock: 'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 6v6l4 2',
  shield: 'M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11z M9 12l2 2 4-5',
  up: 'M7 17 17 7 M8 7h9v9',
  down: 'M17 7 7 17 M7 8v9h9',
  chevron: 'M9 18l6-6-6-6',
  downChevron: 'M6 9l6 6 6-6',
  plus: 'M12 5v14 M5 12h14',
  send: 'M22 2 9 15 M22 2l-7 20-6-7-7-6z',
  card: 'M3 5h18a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z M2 10h20 M6 15h4',
  check: 'M5 12l4 4L19 6',
  logout: 'M10 17l5-5-5-5 M15 12H3 M12 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-6',
  close: 'M6 6l12 12 M18 6 6 18',
  lock: 'M6 10h12v11H6z M8 10V7a4 4 0 1 1 8 0v3',
  activity: 'M2 12h5l3-8 4 16 3-8h5',
  info: 'M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 11v5 M12 8h.01',
} as const

export type IconName = keyof typeof paths

export function Icon({ name, size = 20 }: { name: IconName; size?: number }) {
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d={paths[name]} />
  </svg>
}

export function BrandMark() {
  return <svg className="brand-mark" viewBox="0 0 44 48" fill="none" aria-hidden="true">
    <path d="M22 2 41 9v13c0 11-8 19-19 24C11 41 3 33 3 22V9L22 2Z" fill="#8175FF" />
    <path d="m12 25 6-7 5 6 9-12" stroke="white" strokeWidth="3.5" strokeLinecap="round" strokeLinejoin="round" />
    <path d="m27 12 5-.5-.3 5" stroke="white" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
}
