<script setup lang="ts">
import TablePagination from '../TablePagination.vue'
import { useTablePage } from '../../composables/useTablePage'
import { useListTable } from '../../composables/useListTable'
import {computed,ref,onUnmounted} from 'vue'
import {ElMessage, type TagProps} from 'element-plus'
import {read,send,path,problem,states,axes,codes,type Scale} from '../../api/grading'
import request from '../../api/request'
interface Line{id:number;state:string}
interface Row{id:number;name:string;number:string;status:string;confirmed:boolean;score?:number}
interface Stats{submitted:number;suggested:number;confirmed:number;pending:number;items:Row[];averages:Partial<Scale>;weak:Record<string,number>}
interface Plan{calls:number;errors:number;reused:number;selected:number;token:string;items:Line[]}
const props=defineProps<{tid:number;editable:boolean}>()
const emit=defineEmits<{pick:[id:number]}>()
const root=path(props.tid)
const open=ref(false),busy=ref(false)
const stats=ref<Stats>(),plan=ref<Plan>()
const batch=ref<{state?:string;items?:Line[]}>({})
const ids=ref<number[]>([])
const {page,pageSize,visibleRows}=useTablePage(()=>stats.value?.items??[])
const batchStatuses=computed(()=>new Map((plan.value?.items??batch.value.items??[]).map(line=>[
  line.id,{label:states[line.state],type:stateType(line.state)},
])))
function stateType(state:string):TagProps['type'] {
  switch(state){
    case 'CONFIRMED':case 'PUBLISHED':case 'REUSED':case 'DONE':return 'success'
    case 'FAILED':case 'INVALID':case 'REJECTED':case 'INTERRUPTED':return 'danger'
    case 'PENDING':case 'SUGGESTED':case 'STALE':return 'warning'
    case 'GENERATING':case 'PARSING':case 'RUNNING':return 'primary'
    default:return 'info'
  }
}
const listTable=useListTable(page,pageSize,stats)
function selectRows(rows:Row[]) {
  ids.value=rows.map(row=>row.id)
  plan.value=undefined
}
const count=(state:string)=>batch.value.items?.filter(item=>item.state===state).length??0
let timer:number|undefined
onUnmounted(()=>clearTimeout(timer))
async function refresh(){
  clearTimeout(timer)
  if(!open.value)return
  try{
    batch.value=await read(root+'/batch')
    if(batch.value.state==='RUNNING')timer=window.setTimeout(refresh,1600)
    if(!stats.value||batch.value.state!=='RUNNING'){
      const result=await read<Stats>(root+'/stats')
      listTable.value?.clearSelection()
      stats.value=result
    }
  }catch(e){ElMessage.error(problem(e))}
}
async function action(act:string){
  busy.value=true
  try{
    if(act==='preview')plan.value=await send(root+'/batch/preview',{ids:ids.value})
    else{
      await send(root+'/batch/'+act,{ids:ids.value,token:plan.value?.token})
      plan.value=undefined
      await refresh()
    }
  }catch(e){ElMessage.error(problem(e))}
  finally{busy.value=false}
}
async function download(){
  const response=await request.get(root+'/export',{responseType:'blob'})
  const a=document.createElement('a')
  a.href=URL.createObjectURL(response.data);a.download='已确认批改结果.xlsx';a.click()
  setTimeout(()=>URL.revokeObjectURL(a.href),2000)
}
</script>
<template>
  <el-button @click="open=true;stats=undefined;plan=undefined;ids=[];refresh()">批量批改与统计</el-button>
  <el-drawer v-model="open" title="批改进度与班级统计" size="min(670px,96vw)" append-to-body>
    <section v-if="stats">
      <div class="analysis-metrics counts"><span>已提交 <b>{{stats.submitted}}</b></span><span>已生成 <b>{{stats.suggested}}</b></span><span>已确认 <b>{{stats.confirmed}}</b></span><span>待复核 <b>{{stats.pending}}</b></span></div>
      <article v-if="Object.keys(stats.averages).length" class="analysis-block"><strong>已确认报告维度均分</strong>
        <div v-for="k in codes" :key="k" class="avg"><span>{{axes[k]}}</span><el-progress :percentage="stats.averages[k]||0" color="#168079" :show-text="false"/>{{stats.averages[k]}}</div>
        <p v-for="(n,k) in stats.weak" :key="k">{{k}}　{{n}} 份报告覆盖不全或理解有误</p>
      </article>
      <el-button link type="primary" :disabled="!stats.confirmed" @click="download">导出已确认结果</el-button>
      <el-table ref="listTable" class="teacher-table analysis-records" row-key="id" :data="visibleRows" :max-height="pageSize>10?'65vh':undefined" @selection-change="selectRows">
        <el-table-column v-if="editable" type="selection" width="40" align="center" reserve-selection :selectable="(r:Row)=>!r.confirmed&&!busy&&batch.state!=='RUNNING'"/>
        <el-table-column label="学生" min-width="122"><template #default="{row}">{{row.name}}<span class="sc-secondary">{{row.number}}</span></template></el-table-column>
        <el-table-column label="状态" min-width="96" align="center">
          <template #default="{row}"><el-tag size="small" :type="stateType(row.status)">{{states[row.status]??'—'}}</el-tag></template>
        </el-table-column>
        <el-table-column label="本批次" min-width="118" align="center">
          <template #default="{row}">
            <el-tag v-if="batchStatuses.get(row.id)?.label" size="small" :type="batchStatuses.get(row.id)?.type">{{batchStatuses.get(row.id)?.label}}</el-tag>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="得分" width="76" align="right"><template #default="{row}">{{row.score??'—'}}</template></el-table-column>
        <el-table-column width="82" label="操作" align="center"><template #default="{row}"><el-button plain size="small" type="primary" @click="open=false;emit('pick',row.id)">查看</el-button></template></el-table-column>
      </el-table>
      <TablePagination aria-label="批改记录分页" v-model:current-page="page" v-model:page-size="pageSize" :total="stats.items.length"/>
      <p v-if="batch.state">最近批次　{{states[batch.state]}}　{{batch.items?.filter(l=>!['QUEUED','GENERATING','LOCAL'].includes(l.state)).length}} / {{batch.items?.length}}</p>
      <p v-if="batch.items?.length">已生成 {{count('SUGGESTED')}} 份　复用 {{count('REUSED')}} 份　失败 {{count('FAILED')+count('STALE')}} 份　解析异常 {{count('INVALID')}} 份　已取消 {{count('CANCELLED')}} 份</p>
      <el-button v-if="batch.state==='RUNNING'" :loading="busy" @click="action('cancel')">取消未开始的任务</el-button>
      <template v-else-if="editable">
        <p v-if="plan">选中 {{plan.selected}} 份，可复用 {{plan.reused}} 份，解析异常 {{plan.errors}} 份。预计发起 {{plan.calls}} 次模型请求，结果需逐份确认。</p>
        <el-button v-if="plan" type="primary" :loading="busy" @click="action('start')">确认生成建议</el-button>
        <el-button v-else type="primary" :loading="busy" :disabled="!ids.length" @click="action('preview')">预估请求次数（{{ids.length}}）</el-button>
      </template>
    </section>
  </el-drawer>
</template>
<style scoped>
.counts{--metric-columns:4;gap:12px;color:#3c5566;margin-bottom:16px}
.counts b{display:block;font-size:23px;color:#193e4a;margin-top:4px}
article{margin-bottom:16px}
.avg{display:grid;grid-template-columns:112px 1fr 54px;gap:8px;margin:10px 0}
.el-table{margin-top:15px}
.table-pagination{margin-bottom:15px}
@media(max-width:540px){.counts{--metric-columns:2}}
</style>
