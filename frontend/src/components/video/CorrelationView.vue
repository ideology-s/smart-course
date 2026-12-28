<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {ElMessage} from 'element-plus'
import type {EChartsOption} from 'echarts'
import {analysis,download,stamp,pct,clock,type Overview,type Point,type Result} from '../../api/videoStudy'
import ChartFrame from './ChartFrame.vue'
const props=defineProps<{data:Overview}>()
const exams=props.data.exams
const examId=ref(exams[0]?.id),asset=ref<string>(),chapterId=ref<number>(),nodeId=ref<number>(),metric=ref('coverage')
const raw=ref<Result>(),loading=ref(false),error=ref(false),rerun=ref(0),dates=ref<[Date,Date]>(),open=ref(false),point=ref<Point>()
const names:Record<string,string>={coverage:'视频内容覆盖率（%）',completion:'视频完成率（%）',seconds:'有效播放（分钟）',repeated:'重复观看（分钟）',reviews:'复习会话（次）',node:'知识点片段覆盖率（%）',chapter:'章节内容覆盖率（%）'}
const nodes=computed(()=>[...new Map(props.data.videos.flatMap(v=>v.asset.markers.map(m=>[m.nodeId,m.name] as const))).entries()])
const query=computed(()=>({classId:props.data.classId,examId:examId.value,asset:asset.value,chapterId:chapterId.value,metric:metric.value,
 nodeId:metric.value==='node'?nodeId.value:undefined,since:dates.value?.[0].getTime(),until:dates.value?.[1].getTime()}))
const need=computed(()=>metric.value==='node'&&!nodeId.value?'请选择已有时间标注的知识点':metric.value==='chapter'&&!chapterId.value?'请选择章节':'')
watch(metric,v=>{if(v==='node')nodeId.value=nodes.value[0]?.[0];if(v==='chapter')chapterId.value=props.data.chapters.find(c=>c.id)?.id})
let initial=true
watch([query,rerun],async(_,__,cleanup)=>{
 let live=true;cleanup(()=>{live=false})
 raw.value=undefined;open.value=false;loading.value=false;error.value=false
 if(!examId.value||need.value)return
 loading.value=true
 try{
  const r=await analysis(query.value)
  if(live){
    if(initial&&!r.points.length&&exams.length>1){initial=false;examId.value=exams[1]?.id;return}
    initial=false;raw.value=r
  }
 }catch{if(live)error.value=true}finally{if(live)loading.value=false}
},{immediate:true})
const chart=computed<EChartsOption>(()=>{
 const d=raw.value!
 const x=d.points.map(t=>t.x),lo=Math.min(...x),hi=Math.max(...x),{slope,intercept}=d.stats
 return {
  grid:{left:48,right:22,bottom:82,top:34},
  xAxis:{type:'value',name:names[d.metric],nameLocation:'middle',nameGap:30,min:0},
  yAxis:{type:'value',name:['chapter','node'].includes(d.metric)?'考核掌握度（%）':'考试成绩（百分制）',nameLocation:'end',nameTextStyle:{align:'left'},min:0,max:100},
  dataZoom:[{type:'inside',xAxisIndex:0},{type:'slider',height:17,bottom:7,xAxisIndex:0}],
  tooltip:{renderMode:'richText',confine:true,formatter:args=>{
    if(Array.isArray(args))return ''
    const p=d.points[args.dataIndex]
    return p?[p.person.name+'　'+p.person.number,names[d.metric]+' '+p.x,'有效播放 '+clock(p.seconds)+'　重复 '+clock(p.repeated),
      '覆盖率 '+pct(p.coverage)+'　考核 '+p.score+(p.questions?' · '+p.questions+' 题':'')].join('\n'):''
  }},
  series:[{type:'scatter',symbolSize:11,data:d.points.map(p=>[p.x,p.score]),itemStyle:{opacity:.74,color:'#078c7f'}},
    ...(slope!=null&&intercept!=null?[{type:'line' as const,silent:true,symbol:'none',data:[[lo,lo*slope+intercept],[hi,hi*slope+intercept]],lineStyle:{type:'dashed' as const,color:'#a97042'},tooltip:{show:false}}]:[])]
 }
})
const groupView=ref('groups')
const groups=computed(()=>groupView.value==='groups'?raw.value?.groups:raw.value?.quadrants)
const bars=computed<EChartsOption>(()=>({grid:{top:18,bottom:50,left:40,right:10},xAxis:{type:'category',data:groups.value?.map(g=>g.label),axisLabel:{rotate:23}},yAxis:{type:'value',max:100},tooltip:{trigger:'axis'},series:[{name:'平均成绩',type:'bar',barMaxWidth:32,data:groups.value?.map(g=>g.mean??'-')}]}))
function pick(index:number){point.value=raw.value?.points[index];open.value=!!point.value}
async function save(){try{await download('analysis',query.value)}catch{ElMessage.error('导出失败，请重试')}}
</script>
<template>
<section class="vs-panel">
 <div class="vs-tools">
  <el-select v-model="examId" aria-label="选择考试" placeholder="已发布的独立考试" style="width:210px"><el-option v-for="e in exams" :key="e.id" :label="e.title" :value="e.id"/></el-select>
  <el-select v-model="metric" aria-label="学习指标" style="width:215px"><el-option v-for="(label,k) in names" :key="k" :label="label" :value="k"/></el-select>
  <el-select v-model="chapterId" clearable placeholder="全部章节"><el-option v-for="c in data.chapters.filter(c=>c.id)" :key="c.id" :value="c.id" :label="c.title"/></el-select>
  <el-select v-model="asset" clearable placeholder="全部已布置视频"><el-option v-for="v in data.videos.filter(v=>v.asset.tasks.length)" :key="v.asset.key" :value="v.asset.key" :label="v.asset.title"/></el-select>
  <el-select v-if="metric==='node'" v-model="nodeId" placeholder="知识点"><el-option v-for="[id,label] in nodes" :key="id" :label="label" :value="id"/></el-select>
  <el-date-picker v-model="dates" type="datetimerange" start-placeholder="全部考前记录" end-placeholder="考试开始前" style="max-width:365px"/>
  <el-button :disabled="!raw?.points.length" @click="save">导出分析</el-button>
 </div>
</section>
<el-skeleton v-if="loading" animated :rows="6"/>
<el-empty v-else-if="error" description="无法分析，请检查考试及时间范围"><el-button @click="rerun++">重试</el-button></el-empty>
<el-empty v-else-if="!raw" :description="need||'暂无已发布且具备开始时间的独立考试'"/>
<template v-else>
 <section class="vs-panel">
  <div class="vs-head"><h2>{{raw.exam}}</h2><small>{{raw.since?stamp(raw.since):'可用记录起'}} 至 {{stamp(raw.until)}} 前</small></div>
  <div class="vs-pair">
    <ChartFrame v-if="raw.points.length" :options="chart" style="height:375px" @pick="pick"/><el-empty v-else description="暂无符合条件的学生"/>
    <div class="stat">
      <h3>关联分析</h3>
      <div>有效样本 <b>{{raw.points.length}} / {{raw.total}} 人</b></div>
      <div>学习指标均值 <b>{{raw.stats.meanX??'—'}}</b></div><div>考核平均分 <b>{{raw.stats.meanY??'—'}}</b></div>
      <div>Pearson r <strong>{{raw.stats.pearson?.toFixed(4)??'不可计算'}}</strong></div>
      <div>Spearman ρ <b>{{raw.stats.spearman?.toFixed(4)??'—'}}</b></div>
      <p>{{raw.stats.message}}</p>
      <small v-if="raw.total>raw.points.length">排除 {{raw.total-raw.points.length}} 人　<span v-for="(n,k) in raw.excluded" :key="k">{{k}} {{n}} 人　</span></small>
    </div>
  </div>
  <small>仅统计考前观看记录。虚线为拟合趋势，相关性不能证明因果关系。</small>
 </section>
 <section class="vs-panel">
  <div class="vs-head"><h2>覆盖率分组与成绩</h2><el-radio-group v-model="groupView" size="small"><el-radio-button value="groups">覆盖区间</el-radio-button><el-radio-button :disabled="!raw.quadrants.length" value="quadrants">中位数交叉分组</el-radio-button></el-radio-group></div>
  <small v-if="groupView==='quadrants'">中位数为覆盖率 {{pct(raw.stats.medianCoverage)}}、成绩 {{raw.stats.medianScore}}。相等时归入高组。</small>
  <div class="vs-pair">
    <el-table :data="groups"><el-table-column label="分组" min-width="145" prop="label"/><el-table-column label="人数" width="106"><template #default="{row}">{{row.count||'无样本'}} {{row.count&&row.count<3?'· 较少':''}}</template></el-table-column>
     <el-table-column label="均分"><template #default="{row}">{{row.mean??'—'}}</template></el-table-column>
     <el-table-column label="中位数"><template #default="{row}">{{row.median??'—'}}</template></el-table-column>
     <el-table-column label="及格率"><template #default="{row}">{{pct(row.passRate)}}</template></el-table-column>
     <el-table-column label="平均播放"><template #default="{row}">{{row.seconds==null?'—':clock(row.seconds)}}</template></el-table-column>
    </el-table><ChartFrame :options="bars"/>
  </div>
 </section>
 <el-dialog v-model="open" width="465px" title="考前学习与成绩">
   <div v-if="point" class="stat"><h3>{{point.person.name}}　{{point.person.number}}</h3><p>{{raw.exam}}</p>
    <div>考核得分 <strong>{{point.score}}</strong></div><div>内容覆盖率 <b>{{pct(point.coverage)}}</b></div><div>完成率 <b>{{pct(point.completion)}}</b></div>
    <div>有效播放 <b>{{clock(point.seconds)}}</b></div><div>重复观看 <b>{{clock(point.repeated)}}</b></div><div>复习会话 <b>{{point.reviews}} 次</b></div>
    <router-link :to="{path:'/teacher/grades',query:{classId:data.classId,taskId:raw.examId,studentId:point.person.id,tab:'tasks'}}">查看考核记录</router-link>
   </div>
 </el-dialog>
</template>
</template>
<style scoped>
.stat{background:#f4f8f8;padding:16px 22px;border-radius:7px}.stat>div{display:flex;align-items:center;justify-content:space-between;line-height:34px}
.stat h3{font-size:15px;margin:4px 0 11px}.stat strong{font-size:22px;color:#087e70}.stat p{margin:12px 0;color:#075f5a}.stat a{color:#008479}
</style>
