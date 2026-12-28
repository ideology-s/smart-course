<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { teaching } from '../../stores/teaching'
import { updateCourse, type CourseInfo } from '../../api/courses'
import { uploadFile } from '../../api/resources'

const router = useRouter()
const editing = ref(false)
const saving = ref(false)
const form = reactive<Partial<CourseInfo>>({})
const course = () => teaching.course!
function edit() {
  Object.assign(form,course())
  editing.value = true
}
async function cover(event:Event) {
  const file=(event.target as HTMLInputElement).files?.[0]
  if (!file) return
  if (!/^image\/(png|jpeg|webp)$/.test(file.type) || file.size>5*1024*1024) return ElMessage.warning('请选择小于 5 MB 的 PNG、JPEG 或 WebP 图片')
  saving.value = true
  try { form.coverUrl=(await uploadFile(file)).data.fileUrl } finally { saving.value=false }
}
async function save() {
  saving.value=true
  try {
    const {revision,courseDescription,objectives,credit,hours,department,examType,textbook,prerequisite,coverUrl}=form
    teaching.course=(await updateCourse({revision,courseDescription,objectives,credit,hours,department,examType,textbook,prerequisite,coverUrl})).data
    editing.value=false
    ElMessage.success('课程信息已更新')
  } finally { saving.value=false }
}
</script>
<template>
  <section class="sc-page" v-if="teaching.course">
    <div class="sc-head"><h1>课程建设</h1><div class="sc-tools">
      <el-button @click="router.push('/teacher/knowledge-graph')">知识图谱</el-button>
      <el-button type="primary" @click="router.push('/teacher/courses/'+course().id+'/catalog')">章节目录</el-button>
    </div></div>
    <section class="sc-panel">
      <div class="sc-head"><h2>{{course().courseName}}</h2>
        <el-button v-if="course().canEdit" @click="edit">编辑课程信息</el-button><span v-else>仅课程维护教师可编辑</span></div>
      <div class="details"><div>
        <dl>
          <dt>课程编码</dt><dd>{{course().courseCode}}</dd>
          <dt>开课单位</dt><dd>{{course().department || '未设置'}}</dd>
          <dt>学时 / 学分</dt><dd>{{course().hours ?? '—'}} / {{course().credit ?? '—'}}</dd>
          <dt>考核方式</dt><dd>{{course().examType || '未设置'}}</dd>
          <dt>先修课程</dt><dd>{{course().prerequisite || '未设置'}}</dd>
          <dt>教材</dt><dd>{{course().textbook || '未设置'}}</dd>
        </dl>
      </div><img v-if="course().coverUrl" :src="course().coverUrl" alt="课程封面"/></div>
      <h3>课程简介</h3><p>{{course().courseDescription || '尚未填写课程简介'}}</p>
      <h3>教学目标</h3><p>{{course().objectives || '尚未填写教学目标'}}</p>
    </section>
    <el-dialog v-model="editing" title="编辑课程信息" width="720px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="开课单位"><el-input v-model="form.department" maxlength="120"/></el-form-item>
        <el-form-item label="学时"><el-input-number v-model="form.hours" :min="0" :precision="0"/><span class="field">学分</span><el-input-number v-model="form.credit" :min="0" :precision="1"/></el-form-item>
        <el-form-item label="考核方式"><el-input v-model="form.examType"/></el-form-item>
        <el-form-item label="先修课程"><el-input v-model="form.prerequisite"/></el-form-item>
        <el-form-item label="教材"><el-input v-model="form.textbook"/></el-form-item>
        <el-form-item label="课程简介"><el-input type="textarea" v-model="form.courseDescription" :rows="3" maxlength="2000"/></el-form-item>
        <el-form-item label="教学目标"><el-input type="textarea" v-model="form.objectives" :rows="3" maxlength="2000"/></el-form-item>
        <el-form-item label="课程封面"><input type="file" accept="image/png,image/jpeg,image/webp" @change="cover"/><el-button v-if="form.coverUrl" link @click="form.coverUrl=''">移除封面</el-button></el-form-item>
      </el-form>
      <template #footer><el-button @click="editing=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </section>
</template>
<style scoped>
.details{display:flex;gap:22px;justify-content:space-between}.details>div{flex:1}
dl{display:grid;grid-template-columns:100px 1fr 100px 1fr;gap:18px 12px;font-size:14px}dt{color:#5f7178}dd{margin:0;overflow-wrap:anywhere}
img{width:190px;height:120px;object-fit:cover;border-radius:6px}
h3{border-top:1px solid #e2e9e9;padding-top:21px;font-size:16px;margin:22px 0 9px}
p{white-space:pre-line;line-height:1.9;font-size:14px;color:#435659;overflow-wrap:anywhere}.field{margin:0 18px}
</style>
