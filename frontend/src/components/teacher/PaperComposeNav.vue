<script setup lang="ts">
import { useRouter } from 'vue-router'

defineProps<{
  active: 'manual' | 'auto'
}>()

const router = useRouter()

const goToPaperList = () => router.push({ path: '/teacher/exams', query: { tab: 'papers' } })
const goToManualCompose = () => router.push('/teacher/exams/compose')
const goToAutoCompose = () => router.push('/teacher/exams/compose/auto')
</script>

<template>
  <nav class="paper-compose-nav" aria-label="试卷组卷页面导航">
    <button type="button" class="paper-list-link" @click="goToPaperList">
      <span aria-hidden="true">←</span>
      返回题库组卷
    </button>
    <span class="paper-nav-divider" aria-hidden="true"></span>
    <button
      type="button"
      :class="{ active: active === 'manual' }"
      :aria-current="active === 'manual' ? 'page' : undefined"
      @click="goToManualCompose"
    >
      手动组卷
    </button>
    <button
      type="button"
      :class="{ active: active === 'auto' }"
      :aria-current="active === 'auto' ? 'page' : undefined"
      @click="goToAutoCompose"
    >
      自动组卷
    </button>
  </nav>
</template>

<style scoped>
.paper-compose-nav {
  display: flex;
  width: fit-content;
  max-width: 100%;
  min-height: 48px;
  align-items: center;
  gap: 4px;
  padding: 6px;
  border: 1px solid #e3eaf3;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 6px 18px rgba(36, 58, 95, 0.05);
  box-sizing: border-box;
  overflow-x: auto;
  scrollbar-width: none;
}

.paper-compose-nav::-webkit-scrollbar { display: none; }

.paper-compose-nav button {
  display: inline-flex;
  height: 36px;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 0 16px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #475569;
  cursor: pointer;
  font: inherit;
  font-size: 14px;
  font-weight: 700;
  white-space: nowrap;
  transition: color 0.18s ease, background 0.18s ease;
}

.paper-compose-nav button:hover {
  background: #f4f8fb;
  color: #147c73;
}

.paper-compose-nav button.active {
  background: #eaf7f5;
  color: #147c73;
}

.paper-compose-nav .paper-list-link { color: #64748b; }

.paper-nav-divider {
  width: 1px;
  height: 22px;
  flex: 0 0 1px;
  margin: 0 4px;
  background: #e2e8f0;
}
</style>
