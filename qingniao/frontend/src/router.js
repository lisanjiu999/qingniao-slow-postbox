import { createRouter, createWebHistory } from 'vue-router'
import { store, clearSession, roleHome } from './store'

const routes = [
  { path: '/login', component: () => import('./views/LoginView.vue') },
  { path: '/school', component: () => import('./views/SchoolView.vue'), meta: { role: 'SCHOOL' } },
  { path: '/volunteer', component: () => import('./views/VolunteerView.vue'), meta: { role: 'VOLUNTEER' } },
  { path: '/volunteer/letter/:id', component: () => import('./views/WorkspaceView.vue'), meta: { role: 'VOLUNTEER' } },
  { path: '/supervisor', component: () => import('./views/SupervisorView.vue'), meta: { role: 'SUPERVISOR' } },
  { path: '/', redirect: '/login' },
  { path: '/:pathMatch(.*)*', redirect: '/login' }
]

const router = createRouter({ history: createWebHistory(), routes })

router.beforeEach(to => {
  const home = store.user ? roleHome[store.user.role] : null
  if (store.user && !home) {
    clearSession()
  }
  if (to.meta.role && (!store.user || store.user.role !== to.meta.role)) {
    // 已登录但访问了其他角色页面时直接回自己工作台（由 /login 守卫统一分流）
    return '/login'
  }
  if (to.path === '/login' && store.user && roleHome[store.user.role]) {
    return roleHome[store.user.role]
  }
  return true
})

export default router
