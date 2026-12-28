<script setup lang="ts">
import { useListTable } from '../../composables/useListTable'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { Download, Refresh, Search, Promotion } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { teaching, scopedClasses, selectScope } from '../../stores/teaching'
import { useUserStore } from '../../stores/user'
import { getBook, downloadBook, type BookFilter, type BookStudent, type BookTask, type Book, type GradeRecord } from '../../api/gradebook'
import { errorText, type ReviewRef } from '../../api/gradeActions'
import { fmt, pct, dateTime, states, statusChoices, taskTypes, validRange } from '../../components/grades/gradeLabels'
import GradeAnalytics from '../../components/grades/GradeAnalytics.vue'
import GradeRecordDialog from '../../components/grades/GradeRecordDialog.vue'
import GradeReview from '../../components/grades/GradeReview.vue'
import StudentGradeDrawer from '../../components/grades/StudentGradeDrawer.vue'
import WeightForm from '../../components/grades/WeightForm.vue'
import PublishGrades from '../../components/grades/PublishGrades.vue'
import MasteryPanel from '../../components/grades/MasteryPanel.vue'

const tabs={student:'学生成绩',tasks:'任务成绩',analysis:'班级学情',mastery:'知识点分析',weights:'成绩组成'}
type Tab = keyof typeof tabs
type Target = ReviewRef & {name:string}
const route=useRoute(),router=useRouter(),user=useUserStore()
const classId=computed(()=>teaching.classId || (scopedClasses.value.length===1 ? scopedClasses.value[0]?.id : null))
const tab=ref<Tab>('student')
const book=ref<Book>()
const current=ref<BookFilter>({}), draft=ref<BookFilter>({})
const pending=ref(false),downloading=ref(false), error=ref('')
const selected=ref<BookTask[]>([]), targets=ref<number[]>([])
const studentId=ref<number|null>(null),detail=ref<Target|null>(null),review=ref<Target|null>(null)
const revision=ref(0)
const stats=computed(()=>book.value?.stats)
const task=computed(()=>book.value?.tasks.find(r=>r.taskId===current.value.taskId))
const tasks=computed(()=>(book.value?.tasks ?? []).filter(r=>!draft.value.taskType || r.taskType===draft.value.taskType))
const taskRows=computed(()=>(book.value?.tasks ?? []).filter(t=>{
  const f=current.value
  if (f.taskType&&t.taskType!==f.taskType || f.taskId&&t.taskId!==f.taskId) return false
  if (f.status==='PUBLISHED')return t.published
  if (f.status==='UNPUBLISHED')return !t.published
  return true
}).slice().reverse())
const tableMode=computed(()=>tab.value==='student' || tab.value==='tasks' && !!task.value)
const rangeValid=computed(()=>validRange(draft.value.minScore,draft.value.maxScore))
const possibleTypes=computed(()=>[...new Set(book.value?.tasks.map(t=>t.taskType) || [])])
const canExport=computed(()=>tableMode.value || tab.value==='analysis')
const statusList=computed(()=>tab.value==='tasks'&&!draft.value.taskId
  ? statusChoices.filter(s=>s.value==='PUBLISHED'||s.value==='UNPUBLISHED') : statusChoices)
const taskPage=ref(1)
const page=ref(1),pageSize=ref(10)
function paginate(next:number,size:number){
  if (pending.value || next===book.value?.page && size===book.value?.pageSize)return
  apply({...current.value,page:next,pageSize:size})
}
let epoch=0
function changeClass(id:number){
  if(user.state.user) selectScope(user.state.user.id,teaching.semester,id)
}
function syncUrl(){
  const query:LocationQueryRaw={tab:tab.value}
  for(const [key,value] of Object.entries(current.value)) {
    if(value!=null&&value!=='')query[key]=String(value)
  }
  void router.replace({path:'/teacher/grades',query})
}
function initial(){
  const q=route.query
  const filter:BookFilter={}
  const num=(key:string)=>q[key]!=null && Number.isFinite(Number(q[key])) ? Number(q[key]) : undefined
  filter.page=Number.isInteger(num('page')) && num('page')!>0 ? num('page') : 1
  filter.pageSize=[10,20,50,100].includes(Number(q.pageSize))?Number(q.pageSize):10
  filter.keyword=typeof q.keyword==='string'?q.keyword:undefined
  filter.taskType=typeof q.taskType==='string'?q.taskType:undefined
  filter.taskId=num('taskId')
  filter.status=statusChoices.find(v=>v.value===q.status)?.value
  filter.minScore=num('minScore')
  filter.maxScore=q.action==='risk'?59.99:num('maxScore')
  filter.sort=q.sort==='asc'||q.sort==='desc'?q.sort:undefined
  const requested=String(q.tab)
  tab.value=Object.hasOwn(tabs,requested)?requested as Tab:'student'
  if (num('studentId')) studentId.value=num('studentId')!
  draft.value={...filter}
  current.value=filter
}
async function load() {
  const ticket=++epoch,id=classId.value
  error.value=''
  selected.value=[]
  if(!id){book.value=undefined;return}
  pending.value=true
  try {
    const result=await getBook(id,current.value)
    if(ticket!==epoch || id!==classId.value)return
    if(result.classId!==id) throw new Error('班级数据不匹配，请重新选择。')
    page.value=result.page
    pageSize.value=result.pageSize
    book.value=result
    if(result.total && !result.students.length && result.page>1) apply({...current.value,page:1})
  }catch(e){
    if(ticket===epoch) error.value=errorText(e)
  }finally{if(ticket===epoch)pending.value=false}
}
watch(classId,(id,previous)=>{
  book.value=undefined
  studentId.value=null
  review.value=null
  detail.value=null
  targets.value=[]
  if(!previous) initial()
  else {current.value={page:1,pageSize:10};draft.value={...current.value}}
  if(id) void load()
},{immediate:true})
onBeforeUnmount(()=>{epoch++})
function apply(filters:BookFilter) {
  taskPage.value=1
  current.value={...filters}
  draft.value={...filters}
  syncUrl()
  void load()
}
function search(){
  if(!rangeValid.value)return
  const next={...draft.value,page:1}
  if(tab.value==='tasks' && !next.taskId) {
    next.keyword=undefined
    next.minScore=next.maxScore=undefined
    if(!['PUBLISHED','UNPUBLISHED'].includes(next.status || '')) next.status=undefined
  }
  apply(next)
}
function reset(){
  apply({page:1,pageSize:current.value.pageSize})
}
function switchTab(name:Tab){
  if(tab.value===name)return
  tab.value=name
  const old=current.value
  if (name==='analysis' || name==='student') {draft.value={...old};syncUrl();return}
  if (name==='mastery') {syncUrl();return}
  if(old.taskId||old.status||old.keyword||old.minScore!=null||old.maxScore!=null||old.taskType||old.sort||old.page!==1) reset()
  else {draft.value={...old};syncUrl()}
}
function showTask(id:number) {
  tab.value='tasks'
  apply({page:1,pageSize:current.value.pageSize,taskId:id})
}
function selectRange(min:number,max:number){
  tab.value='student'
  apply({...current.value,page:1,minScore:Math.max(min,current.value.minScore ?? 0),
    maxScore:Math.min(max<100 ? max-0.01 : max,current.value.maxScore ?? 100)})
}
function sortColumn(data:{order:string|null}) {
  apply({...current.value,page:1,sort:data.order==='descending'?'desc':data.order==='ascending'?'asc':undefined})
}
function target(r:GradeRecord,student:BookStudent) {return {taskId:r.taskId,studentId:student.studentId,name:student.name}}
function correction(r:GradeRecord,s:BookStudent){review.value=target(r,s)}
function answer(r:GradeRecord,s:BookStudent){detail.value=target(r,s)}
function submissions(id:number,student?:number){
  void router.push({path:'/teacher/tasks/'+id+'/submissions',query:{fromGrades:'1',studentId:student?.toString()}})
}
function changed(){
  revision.value++
  void load()
}
function saved(bookAfter:Book){
  if(bookAfter.classId!==classId.value)return
  book.value=bookAfter
  changed()
}
async function download() {
  if(!classId.value || downloading.value)return
  downloading.value=true
  try {await downloadBook(classId.value,current.value)}
  catch(e){ElMessage.error(errorText(e))}
  finally{downloading.value=false}
}
const listMode = computed(() => !classId.value || ['student', 'tasks', 'mastery'].includes(tab.value))
useListTable(tab, page, pageSize, taskPage, book, taskRows)
</script>

<template>
  <div class="sc-page grades" :class="{ 'list-page': listMode }">
    <header class="sc-head">
      <div class="heading"><h1>成绩管理</h1>
      </div>
      <div v-if="classId" class="sc-tools">
        <el-popover v-if="book && tab!=='mastery' && tab!=='weights'" placement="bottom-end" :width="315" trigger="click" title="成绩统计口径">
          <template #reference><el-button link>统计说明</el-button></template>
          <div class="grade-method">
            <p>阶段成绩按已发布分数和有效权重计算。完成全部考核后才显示最终成绩。</p>
            <p>任务成绩按已批改的记录折算成百分制。均分、及格率和优秀率只统计有效成绩，60 分及格，90 分优秀。</p>
            <p>待批改和待发布按提交份数统计。</p>
          </div>
        </el-popover>
        <el-button v-if="book && canExport" :icon="Download" :loading="downloading" :disabled="!!error || pending" @click="download">{{ task?'导出任务成绩':'导出成绩' }}</el-button>
        <el-button v-if="book && tab==='tasks' && task && !task.published" type="primary" :icon="Promotion" @click="targets=[task.taskId]">发布成绩</el-button>
        <el-button v-else-if="book && tab==='student'" type="primary" @click="switchTab('tasks')">管理任务成绩</el-button>
      </div>
    </header>
    <section v-if="!classId" class="sc-panel list-stack">
      <div class="sc-head"><h2>选择教学班</h2></div>
      <el-table ref="listTable" class="list-table" height="100%" scrollbar-always-on :data="scopedClasses" row-key="id" empty-text="当前学期暂无可管理的教学班">
        <el-table-column label="教学班" prop="className" min-width="195"/>
        <el-table-column label="学期" prop="semester" min-width="120" />
        <el-table-column label="班级人数" width="120" align="right"><template #default="{row}">{{fmt(row.studentCount)}}</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="{row}">{{row.status==='OPEN'?'开放中':'已结课'}}</template></el-table-column>
        <el-table-column width="156" align="right" label="操作"><template #default="{row}">
          <el-button link type="primary" @click="changeClass(row.id)">查看成绩</el-button>
        </template></el-table-column>
      </el-table>
    </section>
    <el-result v-else-if="error" icon="warning" title="成绩加载失败" :sub-title="error">
      <template #extra><el-button @click="load">重新加载</el-button><el-button @click="reset">清空筛选</el-button></template>
    </el-result>
    <el-skeleton v-else-if="!book || !stats" :rows="9" animated class="sc-panel"/>
    <template v-else>
      <section v-if="tab!=='mastery' && tab!=='weights'" class="sc-panel totals" aria-label="成绩概览">
        <div><span>有效成绩 / 班级人数</span><strong>{{stats.count}} <small>/ {{stats.size}} 人</small></strong></div>
        <div><span>{{ task ? '任务平均分':'阶段平均分' }}</span><strong>{{fmt(stats.average)}}</strong></div>
        <div><span>及格率</span><strong>{{pct(stats.passRate)}}</strong></div>
        <div><span>优秀率</span><strong>{{pct(stats.excellentRate)}}</strong></div>
        <div><span>待批改 / 待发布</span><strong>{{stats.pending}} <small>/ {{stats.ready}} 份</small></strong></div>
      </section>
      <section class="sc-panel grid-panel" :class="{ 'list-stack': listMode }">
        <nav aria-label="成绩管理功能">
          <button v-for="(label,key) in tabs" :key="key" type="button" :aria-pressed="tab===key" @click="switchTab(key)">{{label}}</button>
        </nav>
        <template v-if="tab==='mastery'">
          <MasteryPanel fit-list :key="revision" :class-id="classId" :task-id="current.taskId"/>
        </template>
        <WeightForm v-else-if="tab==='weights'" :book="book" @saved="saved" />
        <div v-else v-loading="pending" class="results" :class="{ 'list-stack': listMode }">
          <div v-if="tab==='tasks' && task" class="sc-head">
            <h2>{{task.taskTitle}}</h2>
            <div class="sc-tools">
              <span>已交 {{task.submitted}} / {{task.expected}} 人　已批 {{task.graded}} 人</span>
              <el-button type="primary" link @click="submissions(task.taskId)">查看提交与批改</el-button>
              <el-button @click="reset">返回任务列表</el-button>
            </div>
          </div>
          <form class="filters" @submit.prevent="search">
            <el-input v-if="tab!=='tasks' || task" v-model="draft.keyword" clearable placeholder="姓名或学号" :prefix-icon="Search" @clear="search"/>
            <el-select v-model="draft.taskType" placeholder="考核类型" clearable aria-label="考核类型" @change="draft.taskId=undefined">
              <el-option v-for="kind in possibleTypes" :key="kind" :label="taskTypes[kind]||kind" :value="kind"/>
            </el-select>
            <el-select v-model="draft.taskId" filterable clearable placeholder="教学任务" aria-label="教学任务" class="task-choice">
              <el-option v-for="item in tasks" :key="item.taskId" :label="item.taskTitle" :value="item.taskId">{{item.taskTitle}} · #{{item.taskId}}</el-option>
            </el-select>
            <el-select v-model="draft.status" clearable placeholder="成绩状态" aria-label="成绩状态">
              <el-option v-for="option in statusList" :key="option.label" :label="option.label" :value="option.value!"/>
            </el-select>
            <div v-if="tab!=='tasks' || task" class="range">
              <el-input-number v-model="draft.minScore" :controls="false" :precision="2" placeholder="最低分" aria-label="最低分"/>
              <span>至</span><el-input-number v-model="draft.maxScore" :controls="false" :precision="2" placeholder="最高分" aria-label="最高分"/>
            </div>
            <div class="sc-tools">
              <el-button type="primary" native-type="submit" :disabled="!rangeValid">查询</el-button>
              <el-button :icon="Refresh" @click="reset">重置</el-button>
            </div>
          </form>
          <p v-if="!rangeValid" role="alert" class="invalid">请输入 0 到 100 的分数范围，最低分不能高于最高分。</p>
          <div v-if="task" class="scope">
            <span>{{task.published?'成绩已发布':'成绩未发布，仅教师可见'}}</span>
          </div>
          <GradeAnalytics v-if="tab==='analysis'" :book="book" :filters="current" @range="selectRange" @task="showTask" />
          <template v-else-if="tab==='tasks' && !task">
            <div class="scope">
              <span>共 {{taskRows.length}} 项任务</span>
              <el-button plain type="primary" :disabled="!selected.length" @click="targets=selected.map(t=>t.taskId)">批量发布成绩{{selected.length?'（'+selected.length+'）':''}}</el-button>
            </div>
            <el-table ref="listTable" class="list-table" height="100%" scrollbar-always-on :data="taskRows.slice((taskPage-1)*10,taskPage*10)" row-key="taskId" empty-text="暂无符合条件的教学任务" @selection-change="selected=$event">
              <el-table-column type="selection" width="42" :selectable="(r:BookTask)=>!r.published" />
              <el-table-column fixed prop="taskTitle" label="任务名称" min-width="204" show-overflow-tooltip>
                <template #default="{row}">
                  <button type="button" class="text-button" @click="showTask(row.taskId)">{{row.taskTitle}}</button>
                  <span class="sc-secondary">{{taskTypes[row.taskType] || row.taskType}} · {{row.totalScore}} 分</span>
                </template>
              </el-table-column>
              <el-table-column label="应参加" prop="expected" align="right" width="78"/>
              <el-table-column label="已提交" prop="submitted" align="right" width="78"/>
              <el-table-column label="待批改" prop="pending" align="right" width="78"/>
              <el-table-column label="已批改" prop="graded" align="right" width="78"/>
              <el-table-column label="已发布" prop="released" align="right" width="78"/>
              <el-table-column label="平均分" width="80" align="right"><template #default="{row}">{{fmt(row.average)}}</template></el-table-column>
              <el-table-column label="最高 / 最低" width="134" align="right"><template #default="{row}">{{fmt(row.highest)}} / {{fmt(row.lowest)}}</template></el-table-column>
              <el-table-column label="发布状态" width="98"><template #default="{row}">{{row.published?'已发布':'未发布'}}</template></el-table-column>
              <el-table-column label="截止时间" width="152"><template #default="{row}">{{dateTime(row.deadlineAt)}}</template></el-table-column>
              <el-table-column label="操作" fixed="right" width="189">
                <template #default="{row}">
                  <el-button link type="primary" @click="showTask(row.taskId)">详情</el-button>
                  <el-button link type="primary" @click="submissions(row.taskId)">{{row.published?'查看提交':'批改'}}</el-button>
                  <el-button v-if="!row.published" link type="primary" @click="targets=[row.taskId]">发布成绩</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-if="taskRows.length>10" :total="taskRows.length" :page-size="10" v-model:current-page="taskPage" layout="total, prev, pager, next"/>
          </template>
          <template v-else>
            <el-table ref="listTable" class="list-table" height="100%" scrollbar-always-on :key="task?.taskId || 'student'" :data="book.students" row-key="studentId" empty-text="没有符合条件的学生"
              :default-sort="current.sort ? {prop:'metric',order:current.sort==='desc'?'descending':'ascending'} : undefined" @sort-change="sortColumn">
              <el-table-column prop="studentNo" label="学号" fixed width="132" show-overflow-tooltip/>
              <el-table-column prop="name" label="姓名" fixed width="115" show-overflow-tooltip>
                <template #default="{row}"><button type="button" class="text-button" @click="studentId=row.studentId">{{row.name}}</button></template>
              </el-table-column>
              <template v-if="task">
                <el-table-column prop="metric" label="百分制" sortable="custom" align="right" width="112"><template #default="{row}"><b>{{fmt(row.record?.percent)}}</b></template></el-table-column>
                <el-table-column label="得分 / 满分" align="right" width="130"><template #default="{row}">{{fmt(row.record?.score)}} / {{task.totalScore}}</template></el-table-column>
                <el-table-column label="提交时间" width="154"><template #default="{row}">{{dateTime(row.record?.submittedAt)}}</template></el-table-column>
                <el-table-column label="成绩状态" width="100"><template #default="{row}">{{states[row.record?.status as GradeRecord['status']] || '—'}}</template></el-table-column>
                <el-table-column label="教师评语" min-width="148" show-overflow-tooltip><template #default="{row}">{{row.record?.comment || '—'}}</template></el-table-column>
              </template>
              <template v-else>
                <el-table-column v-for="(w,i) in book.weights" :key="w.label" :label="w.label+' · '+w.value+'%'" min-width="120" align="right" show-overflow-tooltip>
                  <template #default="{row}">{{fmt(row.components[i]?.percent)}}</template>
                </el-table-column>
                <el-table-column prop="metric" label="阶段成绩" sortable="custom" align="right" width="124">
                  <template #default="{row}"><b :class="{invalid:row.stageScore!=null && row.stageScore<60}">{{fmt(row.stageScore)}}</b></template>
                </el-table-column>
                <el-table-column label="已完成权重" align="right" width="118"><template #default="{row}">{{pct(row.completedWeight)}}</template></el-table-column>
                <el-table-column label="最终成绩" width="102" align="right"><template #default="{row}">{{fmt(row.finalScore)}}</template></el-table-column>
                <el-table-column label="核算状态" width="112"><template #default="{row}">{{row.finalScore!=null?'已核算':row.stageScore!=null?'阶段成绩':'暂无成绩'}}</template></el-table-column>
              </template>
              <el-table-column fixed="right" label="操作" :width="task ? 190 : 108">
                <template #default="{row}">
                  <template v-if="task && row.record">
                    <el-button link type="primary" @click="answer(row.record,row)">详情</el-button>
                    <el-button link type="primary" @click="submissions(task.taskId,row.studentId)">{{task.published?'查看提交':'批改'}}</el-button>
                    <el-button v-if="task.published && row.record.sourceId && row.record.score!=null" link type="primary" @click="correction(row.record,row)">更正</el-button>
                  </template>
                  <el-button v-else link type="primary" @click="studentId=row.studentId">个人详情</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-if="book.total" v-model:current-page="page" v-model:page-size="pageSize" :page-sizes="[10,20,50,100]" :total="book.total"
              layout="total, sizes, prev, pager, next" @change="paginate" />
          </template>
        </div>
      </section>
      <PublishGrades v-model="targets" @published="changed" />
      <StudentGradeDrawer v-model="studentId" :class-id="classId" :revision="revision" @answer="answer" @correct="correction" />
      <GradeRecordDialog v-model="detail" :class-id="classId" :revision="revision" @correct="review=detail" @submissions="detail && submissions(detail.taskId,detail.studentId)"/>
      <GradeReview v-model="review" @saved="changed"/>
    </template>
  </div>
</template>

<style scoped>
.grades{font-variant-numeric:tabular-nums;gap:15px}
.heading{display:flex;align-items:baseline;gap:18px}
.heading span{font-size:14px;color:#4e666e}
.totals{display:grid;grid-template-columns:repeat(5,1fr);padding:17px 0}
.totals>div{display:grid;gap:4px;font-size:14px;color:#445d63;padding:0 clamp(15px,1.8vw,34px)}
.totals>div+div{border-left:1px solid #e2ebe9}
.totals strong{color:#183c39;font-size:25px;font-weight:600;line-height:1.35}
.totals small{color:#506769;font-size:16px;font-weight:400}
.grade-method p{line-height:1.65;margin:0 0 10px}.grade-method p:last-child{margin:0}
.grid-panel{padding-top:0}
.grades.list-page .grid-panel { padding-top:0; }
.list-page nav { margin-bottom:12px; }
.list-page .scope { margin:0 0 10px; }
@media (max-height: 800px) {
  .list-page .totals { padding-block:9px; }
  .list-page nav button { padding-block:11px; }
  .list-page .filters { margin-bottom:9px; }
}
nav{display:flex;gap:30px;border-bottom:1px solid #dfe9e8;margin-bottom:20px}
nav button{font-size:15px;color:#455a60;padding:17px 0 15px;border:0;border-bottom:3px solid transparent;background:transparent}
nav button[aria-pressed=true]{font-weight:600;color:#066f63;border-color:#078271}
nav button:hover,.text-button:hover{color:#159b86}
.filters,.scope{display:flex;align-items:center;gap:10px;flex-wrap:wrap;font-size:13px}
.filters{margin-bottom:14px}
.filters>.el-input{width:166px}
.filters .el-select{width:134px}
.filters .task-choice{width:194px}
.range{display:flex;align-items:center;gap:5px;color:#526971}
.range .el-input-number{width:78px}
.scope{color:#62767d;line-height:1.65;margin:12px 0 16px;justify-content:space-between}
.results .sc-tools{font-size:13px;color:#546a74}
.text-button{max-width:100%;overflow:hidden;text-overflow:ellipsis;display:block;white-space:nowrap;color:#056f66;font-weight:500;padding:0;border:0;text-align:left;background:none}
.invalid{color:#b34427}
.grid-panel :deep(.el-table){font-variant-numeric:tabular-nums}
.grid-panel :deep(.el-table td.el-table__cell){padding:11px 0}
.grid-panel :deep(.el-table .cell){padding-inline:10px}
.grid-panel :deep(.el-table .el-button+.el-button){margin-left:9px}
@media(max-width:1460px){
 .filters{gap:8px}.filters>.el-input{width:146px}.filters .el-select{width:118px}.filters .task-choice{width:165px}
 .grid-panel :deep(.el-table td.el-table__cell){padding:8px 0}
 .totals{padding-block:16px}
}
</style>
