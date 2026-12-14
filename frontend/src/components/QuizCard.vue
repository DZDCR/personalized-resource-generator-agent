<template>
  <el-card class="quiz-card" shadow="hover">
    <div class="question">{{ index }}. {{ item.question }}</div>
    <el-radio-group v-model="selected" :disabled="answered">
      <el-radio v-for="(opt, i) in item.options" :key="i" :label="opt">
        {{ String.fromCharCode(65 + i) }}. {{ opt }}
      </el-radio>
    </el-radio-group>
    <div v-if="answered" class="result" :class="isCorrect ? 'correct' : 'wrong'">
      {{ isCorrect ? '✓ 正确' : '✗ 错误，正确答案：' + item.answer }}
      <div class="explanation">{{ item.explanation }}</div>
    </div>
    <el-button v-if="!answered" type="primary" size="small" @click="submit" :disabled="!selected">
      提交
    </el-button>
  </el-card>
</template>

<script setup>
import { ref } from 'vue'

const props = defineProps({
  item: { type: Object, required: true },
  index: { type: Number, default: 1 }
})

const emit = defineEmits(['submit'])

const selected = ref('')
const answered = ref(false)
const isCorrect = ref(false)

function normalize(value) {
  return String(value ?? '').trim().toLowerCase()
}

/** 兼容模型返回字母（A/B/C）、序号（1/2/3）或选项原文三种答案格式。 */
function answerIndex(answer, options) {
  const text = String(answer ?? '').trim()
  if (!text || !options.length) return -1
  const cleaned = text.replace(/[^A-Za-z0-9]/g, '').toUpperCase()
  if (cleaned.length > 0 && cleaned.length <= 2) {
    const first = cleaned.charCodeAt(0)
    if (first >= 65 && first < 65 + options.length) {
      return first - 65
    }
    if (cleaned.length === 1 && first >= 49 && first <= 57) {
      const index = first - 49
      if (index < options.length) return index
    }
  }
  const plain = text.replace(/^[A-Da-d][.、:：)]\s*/, '').trim()
  return options.findIndex((option) => normalize(option) === normalize(plain))
}

function submit() {
  answered.value = true
  const options = props.item.options || []
  const selectedIndex = options.findIndex((option) => normalize(option) === normalize(selected.value))
  isCorrect.value = selectedIndex >= 0 && selectedIndex === answerIndex(props.item.answer, options)
  emit('submit', { id: props.item.id, answer: selected.value, correct: isCorrect.value })
}
</script>

<style scoped>
.quiz-card { margin-bottom: 16px; }
.question { font-weight: var(--font-weight-bold); margin-bottom: 16px; line-height: 1.6; }
.result { margin-top: 16px; padding: 8px; border-radius: var(--radius-sm); font-size: var(--text-sm); }
.correct { background: var(--color-success-soft); color: var(--color-success); }
.wrong { background: var(--color-danger-soft); color: var(--color-danger); }
.explanation { margin-top: 8px; color: var(--color-text-muted); font-size: var(--text-xs); }
</style>