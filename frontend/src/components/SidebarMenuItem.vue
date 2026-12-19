<template>
  <el-sub-menu v-if="hasChildren" :index="groupIndex">
    <template #title>
      <span class="nav-dot accent" />{{ menu.name }}
    </template>
    <SidebarMenuItem v-for="child in menu.children" :key="child.id" :menu="child" :depth="depth + 1" />
  </el-sub-menu>

  <el-menu-item v-else-if="menu.path" :index="menu.path">
    <span class="nav-dot" :class="{ accent: depth > 0 || menu.path.startsWith('/admin') }" />{{ menu.name }}
  </el-menu-item>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  menu: { type: Object, required: true },
  depth: { type: Number, default: 0 }
})

const hasChildren = computed(() => Array.isArray(props.menu.children) && props.menu.children.length > 0)
const groupIndex = computed(() => props.menu.path || `menu-group-${props.menu.id}`)
</script>

<style scoped>
.nav-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #64748b;
  margin-right: 10px;
  display: inline-block;
  flex: none;
}

.nav-dot.accent {
  background: #a78bfa;
}
</style>
