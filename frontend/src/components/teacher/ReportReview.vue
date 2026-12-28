<script setup lang="ts">
import {computed,nextTick,onMounted,ref} from 'vue'
import {ElMessage} from 'element-plus'
import ReviewTools from './ReviewTools.vue'
import GradingDialogue from './GradingDialogue.vue'
import {axes,codes,path,problem,read,send,states,weighted,type Desk,type Review,type Scale} from '../../api/grading'
const props=defineProps<{tid:number;id:number;editable:boolean;url:string;filename:string;max:number;text:string;requirement:string;initialScore?:number;initialComment?:string}>()
const emit=defineEmits<{saved:[score:number,comment:string]}>()
const url=path(props.tid,props.id)
const desk=ref<Desk>()
const form=ref<Review>({share:false})
const dims=ref<Partial<Scale>>({})
const locked=ref(false)
const error=ref('')
const pane=ref('智能批改')
const panel=ref<HTMLElement>()
const teacherNote=ref('')
const generating=ref(false)
const mode=ref('正文')
const location=ref('')
const quote=ref('')
const page=ref(1)
const doc=ref<HTMLElement>()
const source=computed(()=>{
  try{const link=new URL(props.url,window.location.href)
    if(props.url && link.origin===new URL(import.meta.env.VITE_API_BASE_URL||window.location.href,window.location.href).origin && /^https?:$/.test(link.protocol))return link.href
  }catch{ /* Unavailable attachment */ }
  return ''
})
const pdf=computed(()=>source.value&&/\.pdf$/i.test(props.filename))
const image=computed(()=>source.value&&/\.(png|jpg|jpeg|webp)$/i.test(props.filename))
const suggestion=computed(()=>desk.value?.suggestion)
const amount=computed(()=>desk.value?weighted(dims.value,desk.value.rubric.weights,props.max):undefined)
const changed=computed(()=>amount.value!=null&&form.value.score!=null&&form.value.score!==amount.value)
const generated=computed(()=>!!suggestion.value?.suggestionId)
const published=computed(()=>desk.value?.state==='PUBLISHED')
const confirmed=computed(()=>!!desk.value?.confirmed||desk.value?.state==='CONFIRMED')
const writable=computed(()=>props.editable&&!published.value)
const editable=computed(()=>writable.value&&!locked.value)
const reason=computed(()=>{
  if(published.value)return '成绩已发布，本份作业仅供查看。请在任务中心选择待批改的作业使用智能批改。'
  if(!props.editable)return '当前任务仅供查看。'
  if(confirmed.value)return '教师已确认评分，不能再次发起 AI 批改。发布前仍可手动修改成绩。'
  if(!desk.value?.rubric.enabled)return '智能批改已关闭，可在评分标准中开启。'
  if(['GENERATING','PARSING'].includes(desk.value.state))return '正在处理这份作业，稍后请刷新查看结果。'
  return desk.value.warning
})
function selectPane(tab:string){
  pane.value=tab
  if(panel.value)panel.value.scrollTop=0
}
async function refresh(reset=false){
  const data=await read<Desk>(url)
  desk.value=data
  if(reset){
    const saved=data.confirmed??data.draft
    form.value={score:props.initialScore,comment:props.initialComment,share:false,...saved}
    dims.value={...saved?.dimensions}
  }
}
async function load(){
  locked.value=true;error.value=''
  try{await refresh(true)}catch(e){error.value=problem(e)}finally{locked.value=false}
}
onMounted(load)
async function generate(){
  const note=teacherNote.value.trim()
  if(!desk.value||locked.value||reason.value||(generated.value&&!note))return
  locked.value=true;generating.value=true;error.value=''
  try{
    await send(url+'/generate?force='+generated.value,{
      teacherNote:note,revision:desk.value.revision,suggestionId:suggestion.value?.suggestionId
    })
    await refresh()
    teacherNote.value=''
    form.value.share=false
    selectPane('智能批改')
  }catch(e){
    error.value=(e as {response?:{data?:{message?:string}}})?.response?.data?.message||problem(e)
  }finally{locked.value=false;generating.value=false}
}
function adopt(score:boolean,comment:boolean){
  const a=suggestion.value
  if(!a)return
  if(score){
    dims.value=Object.fromEntries((a.dimensions??[]).map(d=>[d.dimensionCode,d.score]))
    form.value.score=a.score
    form.value.adjustment=''
  }
  if(comment)form.value.comment=a.overallComment
}
function recalc(){
  if(amount.value!=null)form.value.score=amount.value
}
async function save(action:'draft'|'confirmed'|'rejected'){
  if(!desk.value||locked.value)return
  if(action==='confirmed'){
    if(form.value.score==null)return ElMessage.warning('请填写最终成绩')
    if(changed.value&&!form.value.adjustment?.trim())return ElMessage.warning('请填写调整说明')
  }
  const complete=amount.value!=null
  if(action!=='rejected'&&!complete&&codes.some(k=>dims.value[k]!=null))return ElMessage.warning('请补齐四项评分，或清空维度后直接给分')
  locked.value=true;error.value=''
  try{
    const body={...form.value,revision:desk.value.revision,suggestionId:suggestion.value?.suggestionId,dimensions:complete?dims.value:undefined}
    await send(url+'/'+action,body)
    if(action==='confirmed')emit('saved',body.score!,body.comment??'')
    if(action==='rejected'){form.value.share=false;selectPane('智能批改')}
    await refresh()
    ElMessage.success(action==='draft'?'已暂存，学生不可见':action==='confirmed'?'成绩已确认，发布后学生可见':'已拒绝建议，可继续人工评分')
  }catch(e){error.value=problem(e)}
  finally{locked.value=false}
}
async function jump(loc:string,text:string){
  location.value=loc;quote.value=text;mode.value='正文'
  if(loc.includes('页'))page.value=Number(loc.match(/\d+/)?.[0]||1)
  await nextTick()
  const target=doc.value?.querySelector('.focus mark')??doc.value?.querySelector('.focus')
  target?.scrollIntoView({block:'center'})
}
function split(text:string){
  const i=text.indexOf(quote.value)
  return !quote.value||i===-1?[text]:[text.slice(0,i),quote.value,text.slice(i+quote.value.length)]
}
</script>
<template>
  <section class="work">
    <div class="source">
      <header><b>{{filename||'文字作答'}}</b><a v-if="source" :href="source" target="_blank" rel="noopener noreferrer" download>下载原件</a></header>
      <nav><button v-for="tab in (pdf||image?['正文','原件','任务要求']:['正文','任务要求'])" :key="tab" :aria-pressed="mode===tab" @click="mode=tab">{{tab}}</button><small>{{desk?.scope}}</small></nav>
      <div v-if="mode==='正文'" ref="doc" class="paper">
        <p v-if="desk?.warning" class="notice">{{desk.warning}}</p>
        <div v-for="(block,i) in desk?.blocks" :key="i" :class="{focus:location===block.location}">
          <small>{{block.location}}</small>
          <pre v-if="location===block.location">{{split(block.text)[0]}}<mark v-if="split(block.text)[1]">{{quote}}</mark>{{split(block.text)[2]}}</pre>
          <pre v-else>{{block.text}}</pre>
        </div>
        <pre v-if="!desk?.blocks.length">{{text||(locked?'正在读取提交…':'无可提取的文字，请核对原件。')}}</pre>
      </div>
      <div v-else-if="mode==='任务要求'" class="paper"><pre>{{requirement||'未填写作业要求'}}</pre></div>
      <iframe v-else-if="pdf" :src="source+'#page='+page+'&view=FitH&toolbar=1'" :title="filename"/>
      <img v-else-if="image" :src="source" :alt="filename"/>
    </div>
    <div class="review">
      <header class="review-head"><b>{{desk?(desk.state==='PENDING'?'作业评分':states[desk.state]):'正在读取'}}</b>
        <ReviewTools v-if="desk" :tid="tid" :id="id" :desk="desk" @refresh="load"/>
      </header>
      <small v-if="locked&&!generating" role="status">正在处理，请稍候…</small>
      <p v-if="error" class="notice" role="alert">{{error}} <el-button link @click="load">重新读取</el-button></p>
      <template v-if="desk">
        <div class="summary" aria-live="polite">
          <div><span>AI 建议分</span><strong>{{suggestion?.score??'—'}}<small> / {{max}}</small></strong></div>
          <div><span>教师最终分</span>
            <div v-if="writable" class="final">
              <el-input-number v-model="form.score" aria-label="教师最终分" :min="0" :max="max" :precision="2" :controls="false" :disabled="locked" placeholder="未定分"/>
              <small> / {{max}}</small>
            </div>
            <strong v-else>{{form.score??'—'}}<small> / {{max}}</small></strong>
          </div>
        </div>
        <nav aria-label="批改内容"><button v-for="tab in ['智能批改','四维评分','知识点','反馈']" :key="tab" :aria-pressed="pane===tab" @click="selectPane(tab)">{{tab}}</button></nav>
        <div ref="panel" class="review-body">
        <small v-if="suggestion?.reweighted">已按最新权重换算，沿用原有分析。</small>
        <p v-for="flag in suggestion?.reviewFlags" :key="flag" class="notice">{{flag}}</p>
        <GradingDialogue v-if="pane==='智能批改'" v-model="teacherNote" :desk="desk" :max="max" :reason="reason"
          :editable="writable" :busy="locked" :generating="generating" @generate="generate" @adopt="adopt" @basis="selectPane('四维评分')"/>
        <div v-else-if="pane==='四维评分'">
          <div class="line legend"><span>维度（百分制）</span><span>权重</span><span>AI 分</span><span>教师分</span></div>
          <div class="section" v-for="k in codes" :key="k">
            <div class="line"><b>{{axes[k]}}</b><span>{{desk.rubric.weights[k]}}%</span><span>{{suggestion?.dimensions?.find(d=>d.dimensionCode===k)?.score??'—'}}</span>
              <el-input-number v-model="dims[k]" :aria-label="axes[k]+'教师分'" :min="0" :max="100" :precision="2" :controls="false" :disabled="!editable" placeholder="—" @change="recalc"/>
            </div>
            <details v-for="d in suggestion?.dimensions?.filter(x=>x.dimensionCode===k)" :key="k">
              <summary>评分依据 · 折合 {{d.contribution}} 分</summary>
              <p>{{d.reason}}</p><button class="evidence" @click="jump(d.location,d.evidence)">{{d.location}}　“{{d.evidence}}”</button>
              <p>优点　{{d.strengths}}</p><p>不足　{{d.issues}}</p><p>改进　{{d.improvement}}</p>
            </details>
          </div>
          <div class="weighted">教师加权得分　<b>{{amount??'—'}} / {{max}}</b></div>
          <div v-if="editable" class="buttons">
            <el-button v-if="generated" link type="primary" @click="adopt(true,false)">采用建议分</el-button>
            <el-button v-if="generated" link type="primary" @click="adopt(true,true)">采用评分与评语</el-button>
            <el-button link @click="dims={};form.share=false">清空维度</el-button>
          </div>
        </div>
        <div v-else-if="pane==='知识点'">
          <small>仅说明本次报告的覆盖情况，不计入考试掌握度。</small>
          <p v-if="!suggestion?.knowledgePoints?.length">暂无覆盖分析，请核对关联知识点和批改状态。</p>
          <article v-for="n in suggestion?.knowledgePoints" :key="n.knowledgeNodeId"><b>{{n.knowledgeNodeName}} · {{n.correctness}}</b>
            <p>{{n.suggestion}}</p><button v-if="n.location" class="evidence" @click="jump(n.location,n.evidence)">{{n.location}}　{{n.evidence}}</button>
          </article>
        </div>
        <div v-else>
          <article v-if="generated"><b>完成较好</b><p v-for="s in suggestion?.strengths" :key="s">{{s}}</p>
            <b>主要不足</b><p v-for="s in suggestion?.issues" :key="s">{{s}}</p>
            <b>改进建议</b><p v-for="s in suggestion?.improvements" :key="s">{{s}}</p>
          </article><p v-else>可直接在下方填写教师评语。</p>
        </div>
        <section class="feedback">
          <label for="student-comment">给学生的评语</label>
          <el-input v-if="writable" id="student-comment" v-model="form.comment" type="textarea" :rows="3" maxlength="2000" :disabled="locked" placeholder="成绩发布后，学生可见这段评语"/>
          <p v-else>{{form.comment||'暂无评语'}}</p>
          <el-checkbox v-if="writable && amount!=null" v-model="form.share" :disabled="locked">发布时公开四维明细及已核对的反馈</el-checkbox>
        </section>
        </div>
        <footer v-if="writable">
          <el-input v-if="changed" v-model="form.adjustment" aria-label="内部调整说明" :disabled="locked" maxlength="500" :placeholder="'加权分 '+amount+'，请填写调分理由（仅教师可见）'"/>
          <div class="buttons">
            <el-button v-if="generated&&!confirmed" :disabled="locked" text @click="save('rejected')">拒绝建议</el-button>
            <el-button v-if="!confirmed" :disabled="locked" @click="save('draft')">暂存</el-button>
            <el-button type="primary" :disabled="locked" @click="save('confirmed')">{{confirmed?'保存修改':'确认评分'}}</el-button>
          </div>
        </footer>
      </template>
    </div>
  </section>
</template>
<style scoped>
.work{display:grid;grid-template-columns:minmax(0,1.1fr) minmax(340px,1fr);border-top:1px solid #dfe7ed;font-size:14px;line-height:1.65;color:#22394b;font-variant-numeric:tabular-nums;min-width:0;min-height:0}
.review,.source,.review-body{min-width:0;min-height:0;overflow:auto;scrollbar-width:thin;scrollbar-color:#97bab6 transparent}
.source{background:#f2f6f9;border-radius:6px;padding:14px}
.review{display:flex;flex-direction:column;padding:12px 0 0 16px}
.review>*{flex-shrink:0}
.review .review-body{flex:1 1 auto;min-height:155px;padding-right:8px}
.review-head{margin-bottom:8px}
header,nav,.buttons,.summary{display:flex;align-items:center;gap:10px;flex-wrap:wrap}header b{flex:1;overflow-wrap:anywhere}header{margin-bottom:12px}
nav button,.evidence,summary,a{cursor:pointer;color:#10686b;font:inherit}nav button,.evidence{background:none;border:0;padding:6px 0}button:focus-visible,summary:focus-visible{outline:2px solid #157873;outline-offset:2px}
nav{border-bottom:1px solid #d7e3e8;gap:18px;margin-bottom:10px}nav button{color:#4e6276;border-bottom:2px solid transparent}nav button:hover,nav button[aria-pressed=true]{color:#076460;border-color:#14837d;font-weight:600}
small,.legend{color:#526677;font-size:12px}.paper{padding:20px;background:white;border:1px solid #dce5eb;min-height:300px}
pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:3px 0 14px;line-height:1.85;font-family:Consolas,"Microsoft YaHei",sans-serif}
.focus{background:#fff7dc;box-shadow:-4px 0 #cf9420}.focus mark{background:#ffde83;color:#402903}
iframe{border:0;width:100%;height:clamp(325px,calc(100vh - 514px),835px)}img{max-width:100%}
.summary{display:grid;grid-template-columns:1fr 1.15fr;background:#edf6f3;border-radius:7px;padding:9px 14px;margin-bottom:5px;color:#375953}
.summary>div+div{border-left:1px solid #c6ded6;padding-left:14px}
.summary span{font-size:13px}
.summary strong,.final{display:flex;align-items:baseline;gap:6px;min-height:32px;font-size:22px;line-height:1.4;color:#105754}
.final .el-input-number{width:94px}
.final :deep(input){font-size:16px;font-weight:600;color:#1b4038}
.weighted{margin-top:10px;text-align:right}
.feedback{display:grid;gap:7px;margin:14px 0 6px;padding-top:12px;border-top:1px solid #e0e9ed}
.feedback label{font-weight:600}
.feedback p{white-space:pre-wrap}
.line{display:grid;grid-template-columns:1fr 45px 48px 78px;gap:3px;align-items:center}.section,article{padding:10px 0;border-bottom:1px solid #e0e9ed}
.line .el-input-number{width:78px}details{margin-top:3px;font-size:13px}p{margin:6px 0;overflow-wrap:anywhere}.evidence{background:#edf6f6;text-align:left;padding:8px;width:100%}
.buttons{margin-top:10px;justify-content:flex-end;gap:5px}.buttons :deep(.el-button){margin:0}
footer{border-top:1px solid #dfe7ed;padding-top:9px;margin-top:8px}footer .buttons:only-child{margin:0}.notice{color:#88470d;background:#fff5e5;padding:9px}.work ::selection{background:#bee9df}
@media(min-width:1151px) and (max-height:850px){
  .review{padding-top:6px}.review-head{margin-bottom:4px}
  .summary{padding:5px 10px;margin:0}nav{margin-bottom:6px}
}
@media(max-width:1150px){.work{grid-template-columns:minmax(0,1fr)}.review{padding-left:0;overflow:visible}.review .review-body{overflow:visible;min-height:0}.source{max-height:340px}}
@media(max-width:540px){.review nav{gap:12px}.summary{padding:6px}.summary>div+div{padding-left:7px}.line{grid-template-columns:1fr 36px 42px 65px}.line .el-input-number{width:65px}}
</style>
