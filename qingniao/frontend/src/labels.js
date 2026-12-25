export const STATUS_TEXT = {
  POOL: '待接力',
  ASSIGNED: '回信中',
  DELIVERED: '已寄出',
  WAIT_REVIEW: '督导复核中',
  CRISIS_HOLD: '危机干预中',
  CLOSED: '个案已结案'
}

export const LEVEL_TEXT = { GREEN: '晴空', YELLOW: '薄雾', ORANGE: '阵雨', RED: '雷暴预警' }

export const SEV_META = {
  BLOCK: { label: '红线拦截', cls: 'chip-red' },
  SUGGEST: { label: '建议修改', cls: 'chip-sun' },
  PRAISE: { label: '写得真好', cls: 'chip-sage' }
}

export const ROLE_TEXT = { SCHOOL: '校园端', VOLUNTEER: '志愿者端', SUPERVISOR: '督导端' }

export function fmtTime(t) {
  if (!t) return '—'
  if (Array.isArray(t) && t.length >= 3) {
    const pad = n => String(n || 0).padStart(2, '0')
    return `${t[0]}-${pad(t[1])}-${pad(t[2])} ${pad(t[3] || 0)}:${pad(t[4] || 0)}`
  }
  return String(t).replace('T', ' ').slice(0, 16)
}

export function sevOf(a) {
  return a.severity || (['BLOCK', 'SUGGEST', 'PRAISE'].includes(a.type) ? a.type : 'SUGGEST')
}