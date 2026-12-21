<template>
  <div class="code-block">
    <div class="header">
      <span class="lang">{{ language }}</span>
      <button class="copy-btn" @click="copy">复制</button>
    </div>
    <pre class="code"><code>{{ code }}</code></pre>
  </div>
</template>

<script setup>
const props = defineProps({
  language: { type: String, default: 'python' },
  code: { type: String, default: '' }
})

function copy() {
  navigator.clipboard.writeText(props.code || '').catch(() => {})
}
</script>

<style scoped>
.code-block { background: var(--color-surface-soft); border-radius: var(--radius-sm); overflow: hidden; }
.header { display: flex; justify-content: space-between; align-items: center; padding: 8px 16px; background: var(--color-border-soft); font-size: var(--text-xs); }
.lang { font-weight: var(--font-weight-bold); }
.copy-btn { display: inline-flex; align-items: center; justify-content: center; min-width: 44px; min-height: 44px; padding: 0 var(--space-2); border: none; background: var(--color-primary); color: var(--color-on-primary); border-radius: var(--radius-sm); cursor: pointer; font-size: var(--text-xs); }
.code { margin: 0; padding: 16px; overflow-x: auto; font-size: var(--text-xs); line-height: 1.6; }
</style>