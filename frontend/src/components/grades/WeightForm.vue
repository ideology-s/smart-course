<script setup lang="ts">
import { watch, computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Delete } from '@element-plus/icons-vue'
import { saveWeights, type Weight, type Book } from '../../api/gradebook'
import { errorText } from '../../api/gradeActions'
import { refreshTeaching } from '../../stores/teaching'
import { pct, checkWeights } from './gradeLabels'

const props=defineProps<{book:Book}>()
const emit=defineEmits<{ saved:[book:Book] }>()
const rows=ref<Weight[]>([])
const saving=ref(false),error=ref('')
const result=computed(()=>checkWeights(rows.value))
function fill(weights:Weight[]) {
  rows.value=weights.map(w=>({...w,taskCount:props.book.weights.find(v=>v.label===w.label)?.taskCount || 0}))
  error.value=''
}
watch(()=>props.book,book=>fill(book.weights),{immediate:true})
async function save() {
  if (saving.value || result.value.error) return
  saving.value=true
  error.value=''
  try {
    const data=await saveWeights(props.book.classId,rows.value.map(r=>({label:r.label.trim(),value:r.value})),props.book.version)
    if (data.classId!==props.book.classId) return
    emit('saved',data)
    ElMessage.success('成绩组成已保存，已按新权重重新计算。')
    try {await refreshTeaching()} catch {ElMessage.warning('配置已保存，教学班信息刷新失败。')}
  } catch(e){error.value=errorText(e)}
  finally{saving.value=false}
}
</script>
<template>
  <section class="weight-editor">
    <div class="sc-head">
      <h2>{{ book.className }} · 成绩组成</h2>
      <el-button link type="primary" :icon="Plus" :disabled="saving" @click="rows.push({label:'',value:0})">添加组成</el-button>
    </div>
    <p class="scope">同一组成按累计得分与累计满分之比计分。已关联任务的名称不可修改。调整权重将重算阶段成绩和总评，保留原始得分。</p>
    <el-table :data="rows" empty-text="请添加成绩组成">
      <el-table-column label="组成名称" min-width="180">
        <template #default="{row}"><span v-if="row.taskCount">{{row.label}}</span>
          <el-input v-else v-model="row.label" aria-label="组成名称" maxlength="40" placeholder="名称" :disabled="saving"/>
        </template>
      </el-table-column>
      <el-table-column label="关联任务" width="116" align="right"><template #default="{row}">{{row.taskCount || 0}}</template></el-table-column>
      <el-table-column label="当前权重" width="120" align="right">
        <template #default="{row}">{{ pct(book.weights.find(w=>w.label===row.label)?.value) }}</template>
      </el-table-column>
      <el-table-column label="新权重（%）" width="200" align="right">
        <template #default="{row}"><el-input-number v-model="row.value" :aria-label="row.label+'权重'" :precision="2" :disabled="saving" :step="1" controls-position="right" /></template>
      </el-table-column>
      <el-table-column width="64" label="操作" align="right">
        <template #default="{row,$index}"><el-button :disabled="!!row.taskCount || saving" link type="danger" :icon="Delete" :aria-label="'删除'+row.label" @click="rows.splice($index,1)"/></template>
      </el-table-column>
    </el-table>
    <div class="total"><strong>合计　{{pct(result.total)}}</strong><span role="alert">{{ result.error || error }}</span>
      <div><el-button :disabled="saving" @click="fill(book.defaults)">恢复默认</el-button>
        <el-button type="primary" :loading="saving" :disabled="!!result.error" @click="save">保存配置</el-button>
      </div>
    </div>
  </section>
</template>
<style scoped>
.weight-editor{max-width:970px}
.weight-editor :deep(.el-input-number){width:150px}
.total{display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;margin-top:22px}
.total span{color:#b3482c;font-size:14px}
.scope{font-size:14px;line-height:1.7;color:#566c73}
</style>
