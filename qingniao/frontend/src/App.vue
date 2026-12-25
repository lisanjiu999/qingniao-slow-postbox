<script setup>
import { store, clearSession, toast, roleHome } from './store'
import { useRouter, useRoute } from 'vue-router'
import { ROLE_TEXT } from './labels'
import OrigamiBird from './components/OrigamiBird.vue'

const router = useRouter()
const route = useRoute()

function goHome() {
  router.push(store.user ? roleHome[store.user.role] : '/login')
}

function logout() {
  clearSession()
  router.push('/login')
  toast('已退出，青鸟邮局随时欢迎你回来')
}
</script>

<template>
  <header v-if="store.user" class="shell-header">
    <div class="brand" @click="goHome" title="回到工作台">
      <OrigamiBird :size="40" :stage="3" />
      <span>青鸟慢递</span>
    </div>
    <span class="brand-sep"></span>
    <span class="brand-sub">把心事折成一只鸟</span>
    <div class="header-spacer"></div>
    <span class="chip chip-sage">{{ ROLE_TEXT[store.user.role] }}</span>
    <span class="small" style="font-weight:600">{{ store.user.displayName }}</span>
    <span v-if="store.user.teamName" class="chip">{{ store.user.teamName }}</span>
    <button class="btn btn-ghost btn-sm" @click="logout">退出</button>
  </header>

  <router-view v-slot="{ Component }">
    <Transition name="page-fold" mode="out-in">
      <component :is="Component" />
    </Transition>
  </router-view>

  <Transition name="toast-pop">
    <div v-if="store.toastMsg" class="toast" :class="{ err: store.toastErr }">
      <span class="toast-tape"></span>
      {{ store.toastMsg }}
    </div>
  </Transition>
</template>

<style>
.toast-tape {
  position: absolute; left: 50%; top: -9px; width: 54px; height: 14px;
  transform: translateX(-50%) rotate(-2deg);
  background: rgba(216, 193, 138, .72);
  clip-path: polygon(0 0, 100% 0, 100% 30%, 94% 50%, 100% 70%, 100% 100%, 0 100%, 0 75%, 6% 50%, 0 25%);
}
</style>
