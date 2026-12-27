<script setup lang="ts">
import { computed, ref } from 'vue'
import { Close, Plus } from '@element-plus/icons-vue'

interface KnowledgeSuggestion {
  id?: number | string
  name: string
  chapter?: string
}

const props = withDefaults(defineProps<{
  modelValue: string[]
  suggestions?: KnowledgeSuggestion[]
  placeholder?: string
  hint?: string
  disabled?: boolean
  maxSuggestions?: number
}>(), {
  suggestions: () => [],
  placeholder: '输入知识点后回车',
  hint: '',
  disabled: false,
  maxSuggestions: 8,
})

const emit = defineEmits<{
  'update:modelValue': [value: string[]]
}>()

const draft = ref('')
const isFocused = ref(false)
const inputRef = ref<HTMLInputElement | null>(null)

const normalizeTag = (value: string) => value.replace(/\s+/g, ' ').trim()
const splitTags = (value: string) => value
  .split(/[、,，;；\n]/)
  .map(normalizeTag)
  .filter(Boolean)

const emitTags = (tags: string[]) => {
  const seen = new Set<string>()
  const normalized = tags
    .map(normalizeTag)
    .filter((tag) => {
      const key = tag.toLowerCase()
      if (!tag || seen.has(key)) return false
      seen.add(key)
      return true
    })
  emit('update:modelValue', normalized)
}

const addTags = (values: string[]) => {
  if (props.disabled) return
  emitTags([...props.modelValue, ...values])
}

const commitDraft = () => {
  const tags = splitTags(draft.value)
  if (!tags.length) return
  addTags(tags)
  draft.value = ''
}

const removeTag = (tag: string) => {
  if (props.disabled) return
  emitTags(props.modelValue.filter((item) => item !== tag))
}

const focusInput = () => {
  if (!props.disabled) inputRef.value?.focus()
}

const handlePaste = (event: ClipboardEvent) => {
  const text = event.clipboardData?.getData('text') ?? ''
  if (!text) return
  event.preventDefault()
  const tags = splitTags(text)
  if (tags.length) addTags(tags)
}

const handleKeydown = (event: KeyboardEvent) => {
  if (event.key === 'Enter' || event.key === ',' || event.key === '，' || event.key === ';' || event.key === '；') {
    event.preventDefault()
    commitDraft()
    return
  }
  if (event.key === 'Backspace' && !draft.value && props.modelValue.length) {
    removeTag(props.modelValue[props.modelValue.length - 1])
  }
}

const availableSuggestions = computed(() => {
  const selected = new Set(props.modelValue.map((tag) => tag.toLowerCase()))
  return props.suggestions
    .filter((item) => item.name && !selected.has(item.name.toLowerCase()))
    .slice(0, props.maxSuggestions)
})
</script>

<template>
  <div class="knowledge-tag-field" :class="{ focused: isFocused, disabled }">
    <div class="knowledge-tag-box" @click="focusInput">
      <span v-for="tag in modelValue" :key="tag" class="knowledge-tag">
        {{ tag }}
        <button v-if="!disabled" type="button" @click.stop="removeTag(tag)">
          <el-icon><Close /></el-icon>
        </button>
      </span>
      <input
        ref="inputRef"
        v-model="draft"
        :disabled="disabled"
        :placeholder="modelValue.length ? '' : placeholder"
        @blur="isFocused = false; commitDraft()"
        @focus="isFocused = true"
        @keydown="handleKeydown"
        @paste="handlePaste"
      >
    </div>
    <div v-if="availableSuggestions.length && !disabled" class="knowledge-suggestions">
      <button v-for="item in availableSuggestions" :key="item.id ?? item.name" type="button" @click="addTags([item.name])">
        <el-icon><Plus /></el-icon>
        <span>{{ item.name }}</span>
        <em v-if="item.chapter">{{ item.chapter }}</em>
      </button>
    </div>
    <p v-if="hint" class="knowledge-tag-hint">{{ hint }}</p>
  </div>
</template>

<style scoped>
.knowledge-tag-field {
  width: 100%;
}

.knowledge-tag-box {
  display: flex;
  min-height: 44px;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 7px 10px;
  border: 1px solid #dce4f0;
  border-radius: 7px;
  background: #ffffff;
  transition: border-color .16s ease, box-shadow .16s ease;
  box-sizing: border-box;
  cursor: text;
}

.knowledge-tag-field.focused .knowledge-tag-box {
  border-color: #2fb8aa;
  box-shadow: 0 0 0 2px rgba(47, 184, 170, .12);
}

.knowledge-tag-field.disabled .knowledge-tag-box {
  background: #f8fafc;
  cursor: default;
}

.knowledge-tag {
  display: inline-flex;
  height: 28px;
  align-items: center;
  gap: 6px;
  padding: 0 8px 0 10px;
  border: 1px solid #bdeee6;
  border-radius: 6px;
  background: #f0fdfa;
  color: #0f8f7f;
  font-size: 13px;
  font-weight: 700;
  line-height: 1;
}

.knowledge-tag button {
  display: inline-flex;
  width: 16px;
  height: 16px;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: rgba(15, 143, 127, .12);
  color: #0f8f7f;
  cursor: pointer;
}

.knowledge-tag button:hover {
  background: rgba(15, 143, 127, .2);
}

.knowledge-tag-box input {
  min-width: 180px;
  flex: 1;
  height: 28px;
  border: 0;
  outline: 0;
  color: #14213d;
  font-size: 14px;
}

.knowledge-tag-box input::placeholder {
  color: #a8b3c3;
}

.knowledge-suggestions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.knowledge-suggestions button {
  display: inline-flex;
  min-height: 28px;
  align-items: center;
  gap: 5px;
  padding: 0 9px;
  border: 1px solid #dbe7f3;
  border-radius: 6px;
  background: #fbfdff;
  color: #42526e;
  font-size: 12px;
  cursor: pointer;
}

.knowledge-suggestions button:hover {
  border-color: #93d8d1;
  color: #0f8f7f;
  background: #f0fdfa;
}

.knowledge-suggestions em {
  color: #94a3b8;
  font-style: normal;
}

.knowledge-tag-hint {
  margin: 8px 0 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}
</style>