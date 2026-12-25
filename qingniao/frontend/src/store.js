import { reactive } from 'vue'

export const roleHome = { SCHOOL: '/school', VOLUNTEER: '/volunteer', SUPERVISOR: '/supervisor' }

function loadSaved() {
  try {
    const raw = localStorage.getItem('qn_session')
    if (!raw) return null
    const s = JSON.parse(raw)
    if (!s || typeof s.token !== 'string' || !s.token || !s.user || !roleHome[s.user.role]) {
      localStorage.removeItem('qn_session')
      return null
    }
    return s
  } catch {
    localStorage.removeItem('qn_session')
    return null
  }
}

const saved = loadSaved()

export const store = reactive({
  token: saved?.token || '',
  user: saved?.user || null,
  toastMsg: '',
  toastErr: false
})

export function setSession(token, user) {
  store.token = token
  store.user = user
  try { localStorage.setItem('qn_session', JSON.stringify({ token, user })) } catch {}
}

export function clearSession() {
  store.token = ''
  store.user = null
  try { localStorage.removeItem('qn_session') } catch {}
}

let toastTimer = null
export function toast(msg, err = false) {
  store.toastMsg = msg
  store.toastErr = err
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { store.toastMsg = '' }, 3200)
}
