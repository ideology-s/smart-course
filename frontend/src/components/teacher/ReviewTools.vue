<script setup lang="ts">
import {ref} from 'vue'
import {ElMessage} from 'element-plus'
import {path,read,saveRubric,problem,states,axes,codes,type Desk,type Rubric,type Review,type Advice} from '../../api/grading'
import GradingRubric from './GradingRubric.vue'
const props=defineProps<{desk:Desk;tid:number;id:number;questions?:{id:number;stem:string;maxScore:number}[]}>()
const emit=defineEmits<{refresh:[]}>()
const config=ref<Rubric>()
const history=ref(false)
const saving=ref(false)
const record=ref<{review?:Review;value?:Advice;meter?:{provider:string;model:string;millis:number};rubric?:Rubric;errorCode?:number}>()
let ticket=0
async function inspect(event:number){
  const n=++ticket
  record.value=undefined
  try{
    const data=await read<NonNullable<typeof record.value>>(path(props.tid,props.id)+'/history/'+event)
    if(n===ticket)record.value=data
  }catch(e){ElMessage.error(problem(e))}
}
async function save(){
  if(!config.value)return
  saving.value=true
  try{await saveRubric(props.tid,config.value);config.value=undefined;emit('refresh');ElMessage.success('评分标准已更新')}
  catch(e){ElMessage.error(problem(e))}
  finally{saving.value=false}
}
</script>
<template>
  <el-button link type="primary" @click="config=JSON.parse(JSON.stringify(desk.rubric))">评分标准</el-button>
  <el-button link type="primary" @click="history=true;record=undefined">批改历史</el-button>
  <el-dialog :model-value="!!config" width="min(620px,94vw)" append-to-body title="任务评分标准" @close="config=undefined">
    <GradingRubric v-if="config" v-model="config" :questions="questions" scope/>
    <p>适用于本任务所有提交。仅调整权重会重新换算建议分，已确认的分数保持不变。</p>
    <template #footer><el-button @click="config=undefined">关闭</el-button><el-button v-if="desk.state!=='PUBLISHED'" type="primary" :loading="saving" @click="save">保存标准</el-button></template>
  </el-dialog>
  <el-drawer v-model="history" title="批改历史" size="min(520px,96vw)" append-to-body>
    <p v-if="!desk.history.length">尚无复核记录</p>
    <article v-if="record">
      <strong v-if="record.meter">{{record.meter.provider}} · {{record.meter.model}} · {{record.meter.millis}} ms</strong>
      <p v-if="record.rubric">{{record.rubric.template}} · 版本 {{record.rubric.version}}</p>
      <p v-if="record.errorCode">未生成有效建议（{{record.errorCode}}）</p>
      <p v-if="record.value">{{record.value.score??''}} {{record.value.overallComment}}</p>
      <p v-if="record.review">{{record.review.score??''}} {{record.review.comment}} {{record.review.adjustment}}</p>
      <p v-for="d in record.value?.dimensions" :key="d.dimensionCode">{{d.dimensionName}} {{d.score}}　{{d.reason}}</p>
      <p v-if="record.review?.dimensions"><span v-for="k in codes" :key="k">{{axes[k]}} {{record.review.dimensions[k]}}　</span></p>
      <p v-for="q in record.value?.questions" :key="q.questionId">题目 {{q.questionId}} · {{q.score}} 分　{{q.comment}}</p>
    </article>
    <button class="event" v-for="h in desk.history" :key="h.id" @click="inspect(h.id)">
      <b>{{states[h.state]}} {{h.current?'':'· 历史版本'}}</b>　{{h.time.replace('T',' ').slice(0,19)}}　教师 {{h.teacherId}}
    </button>
  </el-drawer>
</template>
<style scoped>
.event{display:block;background:white;color:#2c4257;text-align:left;cursor:pointer;width:100%;border:none;border-bottom:1px solid #e0e8ed;padding:16px 5px}.event:hover,article{background:#eef8f6}article{padding:12px;line-height:1.7;overflow-wrap:anywhere}
</style>
