<template>
  <div class="mindmap-container">
    <div v-if="!rows.length" class="empty">暂无思维导图数据</div>
    <div v-else class="mindmap">
      <div
        v-for="(row, index) in rows"
        :key="`${row.depth}-${index}-${row.label}`"
        class="mindmap-row"
        :style="{ paddingLeft: `${row.depth * 20}px` }"
      >
        <span class="mindmap-branch" :class="{ root: row.depth === 0 }" />
        <span class="mindmap-label" :class="{ root: row.depth === 0 }">{{ row.label }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 导图 JSON：支持 [{content, children}]、{root: ...}、{jsonTree: "..."} 或 JSON 字符串 */
  jsonTree: { type: [String, Object, Array], default: '' }
})

const rows = computed(() => flatten(parseTree(props.jsonTree)))

function parseTree(input) {
  if (input == null || input === '') return []
  try {
    const value = typeof input === 'string' ? JSON.parse(input) : input
    return normalize(value)
  } catch {
    // 不是 JSON 时按单个根节点文本展示，至少比原样打印一大段字符串可读
    return [{ label: String(input), children: [] }]
  }
}

function normalize(value) {
  if (value == null) return []
  if (Array.isArray(value)) {
    return value.map(normalizeNode).filter(Boolean)
  }
  if (typeof value === 'object') {
    if (value.jsonTree != null) return normalize(value.jsonTree)
    if (value.root != null) return normalize(value.root)
    const node = normalizeNode(value)
    return node ? [node] : []
  }
  return [{ label: String(value), children: [] }]
}

function normalizeNode(node) {
  if (node == null) return null
  if (typeof node === 'string' || typeof node === 'number') {
    return { label: String(node), children: [] }
  }
  if (typeof node !== 'object') return null
  const label = node.content ?? node.title ?? node.name ?? node.label ?? node.topic ?? '节点'
  const children = Array.isArray(node.children)
    ? node.children.map(normalizeNode).filter(Boolean)
    : []
  return { label: String(label), children }
}

function flatten(nodes, depth = 0, result = []) {
  for (const node of nodes) {
    result.push({ label: node.label, depth })
    flatten(node.children, depth + 1, result)
  }
  return result
}
</script>

<style scoped>
.mindmap-container {
  border: 1px solid var(--color-border-soft);
  border-radius: var(--radius-md);
  padding: 16px;
  min-height: 200px;
}

.empty {
  color: var(--color-text-muted);
  text-align: center;
  padding: 40px;
}

.mindmap {
  max-height: 520px;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.mindmap-row {
  display: flex;
  align-items: center;
  gap: 8px;
  position: relative;
}

.mindmap-branch {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-primary, #1f6feb);
  flex: none;
}

.mindmap-branch.root {
  width: 10px;
  height: 10px;
  background: var(--color-success, #1a7f37);
}

.mindmap-label {
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
  line-height: 1.6;
}

.mindmap-label.root {
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
  font-size: var(--text-base);
}
</style>
