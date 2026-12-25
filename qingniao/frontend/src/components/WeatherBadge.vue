<script setup>
import { computed } from 'vue'
import { LEVEL_TEXT } from '../labels'

const props = defineProps({ level: { type: String, default: 'GREEN' } })
const label = computed(() => LEVEL_TEXT[props.level] || '晴空')
</script>

<template>
  <span class="weather-badge" :class="'wb-' + level">
    <!-- 折纸多边形天气图标：青白/彩纸切面 + 白棱线 -->
    <svg width="17" height="17" viewBox="0 0 20 20" fill="none" aria-hidden="true">
      <!-- 晴空：八折纸太阳 -->
      <template v-if="level === 'GREEN'">
        <polygon points="10,1.5 13,4.5 17,4 16,8 18.5,11 15,13 14,17 10,15.5 6,17 5,13 1.5,11 4,8 3,4 7,4.5" fill="currentColor" opacity=".2"/>
        <polygon points="10,4.5 13.8,6.2 15.5,10 13.8,13.8 10,15.5 6.2,13.8 4.5,10 6.2,6.2" fill="currentColor"/>
        <polygon points="10,4.5 13.8,6.2 10,10" fill="#fff" opacity=".32"/>
        <polygon points="10,4.5 6.2,6.2 10,10" fill="#fff" opacity=".15"/>
      </template>
      <!-- 薄雾：层叠错落的纸带 -->
      <template v-else-if="level === 'YELLOW'">
        <polygon points="2,4.5 16,4.5 18,6.5 4,6.5" fill="currentColor" opacity=".55"/>
        <polygon points="1,8.8 15,8.8 17,11 3,11" fill="currentColor"/>
        <polygon points="3,13 18,13 16,15 5,15" fill="currentColor" opacity=".7"/>
      </template>
      <!-- 阵雨：折纸菱形雨滴 -->
      <template v-else-if="level === 'ORANGE'">
        <polygon points="4,8 6,4 11,2 16,4 18,8" fill="currentColor" opacity=".45"/>
        <polygon points="5,11.5 7,14 5,18 3,14" fill="currentColor"/>
        <polygon points="10,12 12,14.5 10,19 8,14.5" fill="currentColor" opacity=".85"/>
        <polygon points="15,10.5 17,13 15,17 13,13" fill="currentColor"/>
      </template>
      <!-- 雷暴：尖锐折面闪电 -->
      <template v-else>
        <polygon points="5,2 15,2 18,7 12,8.5" fill="currentColor" opacity=".28"/>
        <polygon points="11,2 5,11 9.5,11 7.5,19 17,8 12,8 14.5,2" fill="currentColor"/>
        <polygon points="11,2 9.5,11 12,8 14.5,2" fill="#fff" opacity=".3"/>
      </template>
    </svg>
    {{ label }}
  </span>
</template>
