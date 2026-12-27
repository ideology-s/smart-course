<script setup lang="ts">
import { computed, inject, onBeforeUnmount, shallowRef } from 'vue'
import { Editor as WangEditor, Toolbar as WangToolbar } from '@wangeditor/editor-for-vue'
import type { IDomEditor, IEditorConfig, IToolbarConfig } from '@wangeditor/editor'

type QuestionType = 'single' | 'multiple' | 'fill' | 'judge' | 'short'
type Difficulty = 'easy' | 'medium' | 'hard'

const props = defineProps<{
  type: QuestionType
}>()

const stem = defineModel<string>('stem', { required: true })
const difficulty = defineModel<Difficulty>('difficulty', { required: true })
const score = defineModel<number>('score', { required: true })
const options = defineModel<string[]>('options', { required: true })
const answerChoices = defineModel<string[]>('answerChoices', { required: true })
const fillAnswers = defineModel<string[]>('fillAnswers', { required: true })
const judgeAnswer = defineModel<string>('judgeAnswer', { required: true })
const shortAnswer = defineModel<string>('shortAnswer', { required: true })
const analysis = defineModel<string>('analysis', { required: true })

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const editorRef = shallowRef<IDomEditor>()
const choiceLetters = ['A', 'B', 'C', 'D', 'E', 'F']
const isChoiceQuestion = computed(() => props.type === 'single' || props.type === 'multiple')

const toolbarConfig: Partial<IToolbarConfig> = {
  toolbarKeys: [
    'headerSelect',
    'bold',
    'italic',
    'underline',
    '|',
    'bulletedList',
    'numberedList',
    'insertLink',
    'uploadImage',
    'codeBlock',
    '|',
    'undo',
    'redo',
  ],
}

const editorConfig: Partial<IEditorConfig> = {
  placeholder: '请输入题目内容',
  MENU_CONF: {
    uploadImage: {
      customUpload(file: File, insertFn: (url: string, alt: string, href: string) => void) {
        const reader = new FileReader()
        reader.onload = () => insertFn(String(reader.result ?? ''), file.name, '')
        reader.readAsDataURL(file)
      },
    },
  },
}

const handleEditorCreated = (editor: IDomEditor) => {
  editorRef.value = editor
}

onBeforeUnmount(() => {
  editorRef.value?.destroy()
})

const getOptionLetter = (index: number) => choiceLetters[index] ?? String.fromCharCode(65 + index)

const addChoiceOption = () => {
  if (options.value.length >= choiceLetters.length) {
    showTeacherToast?.('最多支持 6 个选项')
    return
  }
  options.value.push('')
}

const removeChoiceOption = (index: number) => {
  if (options.value.length <= 2) {
    showTeacherToast?.('选择题至少保留 2 个选项')
    return
  }
  options.value.splice(index, 1)
  answerChoices.value = []
}

const setSingleAnswer = (letter: string) => {
  answerChoices.value = [letter]
}

const toggleMultipleAnswer = (letter: string) => {
  answerChoices.value = answerChoices.value.includes(letter)
    ? answerChoices.value.filter((item) => item !== letter)
    : [...answerChoices.value, letter].sort()
}

const addFillAnswer = () => {
  fillAnswers.value.push('')
}

const removeFillAnswer = (index: number) => {
  if (fillAnswers.value.length <= 1) return
  fillAnswers.value.splice(index, 1)
}

const answerSummary = computed(() => {
  if (props.type === 'single') return answerChoices.value[0] || '待设置'
  if (props.type === 'multiple') return answerChoices.value.join('') || '待设置'
  return ''
})
</script>

<template>
  <div class="shared-question-editor">
    <div class="question-meta-grid">
      <el-form-item label="题目难度">
        <el-select v-model="difficulty">
          <el-option label="简单" value="easy" />
          <el-option label="中等" value="medium" />
          <el-option label="困难" value="hard" />
        </el-select>
      </el-form-item>
      <el-form-item label="题目分值">
        <el-input-number v-model="score" :min="1" :max="100" controls-position="right" />
      </el-form-item>
    </div>

    <el-form-item label="题目内容" required>
      <div class="question-editor-shell">
        <WangToolbar :editor="editorRef" :default-config="toolbarConfig" class="question-editor-toolbar" />
        <WangEditor v-model="stem" :default-config="editorConfig" class="question-editor-content" @on-created="handleEditorCreated" />
      </div>
    </el-form-item>

    <el-form-item v-if="isChoiceQuestion" label="选项与正确答案" required>
      <div class="choice-editor-list">
        <div v-for="(_, index) in options" :key="index" class="choice-editor-row">
          <button
            type="button"
            class="choice-letter"
            :class="{ active: answerChoices.includes(getOptionLetter(index)) }"
            @click="type === 'single' ? setSingleAnswer(getOptionLetter(index)) : toggleMultipleAnswer(getOptionLetter(index))"
          >
            {{ getOptionLetter(index) }}
          </button>
          <el-input v-model="options[index]" :placeholder="`请输入选项 ${getOptionLetter(index)} 内容`" />
          <el-button text type="danger" @click="removeChoiceOption(index)">删除</el-button>
        </div>
        <el-button text type="primary" @click="addChoiceOption">+ 添加选项</el-button>
        <div class="answer-summary">
          <span>正确答案</span>
          <strong>{{ answerSummary }}</strong>
          <em>{{ type === 'single' ? '点击字母设置唯一答案' : '点击字母可设置多个答案' }}</em>
        </div>
      </div>
    </el-form-item>

    <el-form-item v-else-if="type === 'fill'" label="参考答案" required>
      <div class="fill-answer-list">
        <div v-for="(_, index) in fillAnswers" :key="index" class="fill-answer-row">
          <span>第{{ index + 1 }}空</span>
          <el-input v-model="fillAnswers[index]" placeholder="输入答案" />
          <el-button v-if="fillAnswers.length > 1" text type="danger" @click="removeFillAnswer(index)">删除</el-button>
        </div>
        <el-button text type="primary" @click="addFillAnswer">+ 添加更多</el-button>
      </div>
    </el-form-item>

    <el-form-item v-else-if="type === 'judge'" label="正确答案" required>
      <el-radio-group v-model="judgeAnswer">
        <el-radio-button value="对">正确</el-radio-button>
        <el-radio-button value="错">错误</el-radio-button>
      </el-radio-group>
    </el-form-item>

    <el-form-item v-else label="参考答案" required>
      <el-input v-model="shortAnswer" type="textarea" :rows="3" placeholder="请输入参考答案或评分要点" />
    </el-form-item>

    <el-form-item label="答案解析">
      <el-input v-model="analysis" type="textarea" :rows="3" placeholder="请输入答案解析" />
    </el-form-item>
  </div>
</template>

<style scoped>
.shared-question-editor {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.shared-question-editor :deep(.el-form-item) {
  margin-bottom: 0;
}

.shared-question-editor :deep(.el-form-item__label) {
  color: #42526e;
  font-weight: 700;
}

.question-meta-grid {
  display: grid;
  grid-template-columns: minmax(180px, 1fr) minmax(160px, 0.7fr);
  gap: 18px;
}

.question-meta-grid :deep(.el-select),
.question-meta-grid :deep(.el-input-number) {
  width: 100%;
}

.question-editor-shell {
  width: 100%;
  min-width: 0;
  overflow: hidden;
  border: 1px solid #dce4f0;
  border-radius: 7px;
  background: #ffffff;
  --w-e-textarea-bg-color: #ffffff;
  --w-e-textarea-color: #14213d;
  --w-e-toolbar-bg-color: #fbfcff;
  --w-e-toolbar-color: #42526e;
  --w-e-toolbar-border-color: #dce4f0;
}

.question-editor-toolbar {
  position: relative;
  z-index: 2;
  width: 100%;
  min-width: 0;
  border-bottom: 1px solid #dce4f0;
}

.question-editor-toolbar :deep(.w-e-bar) {
  display: flex !important;
  flex-wrap: wrap;
  width: 100%;
  min-width: 0;
  overflow: visible;
}

.question-editor-toolbar :deep(.w-e-bar-item) {
  flex: 0 0 auto;
}

.question-editor-content {
  width: 100%;
  height: 190px;
  overflow-y: auto;
}

.choice-editor-list,
.fill-answer-list {
  display: flex;
  width: 100%;
  flex-direction: column;
  gap: 12px;
}

.choice-editor-row,
.fill-answer-row {
  display: grid;
  grid-template-columns: 42px minmax(0, 1fr) 52px;
  align-items: center;
  gap: 10px;
}

.fill-answer-row {
  grid-template-columns: 74px minmax(0, 1fr) 52px;
}

.fill-answer-row > span {
  color: #42526e;
  font-weight: 700;
}

.choice-letter {
  width: 38px;
  height: 38px;
  border: 1px solid #dce4f0;
  border-radius: 50%;
  background: #ffffff;
  color: #42526e;
  font-weight: 700;
  cursor: pointer;
}

.choice-letter.active {
  border-color: #4f7cff;
  background: #4f7cff;
  color: #ffffff;
}

.answer-summary {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 7px;
  background: #f8fafc;
}

.answer-summary span { color: #64748b; font-weight: 700; }
.answer-summary strong { color: #2fb8aa; font-size: 16px; }
.answer-summary em { color: #94a3b8; font-size: 12px; font-style: normal; }

@media (max-width: 720px) {
  .question-meta-grid { grid-template-columns: 1fr; }
}
</style>
