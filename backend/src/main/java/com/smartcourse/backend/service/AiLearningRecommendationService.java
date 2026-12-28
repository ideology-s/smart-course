package com.smartcourse.backend.service;

import com.smartcourse.backend.repository.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class AiLearningRecommendationService {
    private static final String SYSTEM_PROMPT = """
            你是文枢智慧课程平台的个性化学习内容推荐助手。
            请根据学生成绩、任务完成情况、低分任务、薄弱知识点和课程资源，
            生成学生可执行的个性化学习建议。
            推荐必须基于输入中的真实任务、资源和知识点，不要编造不存在的 resourceId 或 taskId。
            weakPoints 仅使用输入知识点的原名，无证据时返回空数组。只输出 JSON，不要 Markdown，不要解释，不要代码块。
            JSON 格式：
            {"summary":"一句话概述","priority":"最优先处理建议",
             "weakPoints":["知识点"],
             "resources":[{"resourceId":1,"title":"资源标题","type":"VIDEO","reason":"推荐原因"}],
             "tasks":[{"taskId":1,"title":"任务标题","reason":"建议原因"}],
             "actions":["可执行学习动作"]}
            """;

    private final AiRouter router;
    private final AiSuggestions history;
    private final GradebookService book;
    private final KnowledgeMasteryService mastery;
    private final VideoInsights videos;
    private final CourseResourceRepository resources;
    private final LearningTaskRepository tasks;
    private final PythonCourseService course;

    public AiLearningRecommendationService(AiRouter router,AiSuggestions history,GradebookService book,
            KnowledgeMasteryService mastery,VideoInsights videos,CourseResourceRepository resources,
            LearningTaskRepository tasks,PythonCourseService course){
        this.router=router;this.history=history;this.book=book;this.mastery=mastery;this.videos=videos;
        this.resources=resources;this.tasks=tasks;this.course=course;
    }
    public Map<String,Object> generateRecommendation(Long classId,Long studentId){
        var context=DirectModelClient.JSON.createObjectNode();
        context.put("course","Python");
        var grades=context.putArray("grades");
        book.studentRelease(classId,studentId).records().stream()
            .sorted(Comparator.comparing(com.smartcourse.backend.entity.GradeItem::getTaskId).reversed())
            .limit(30).forEach(g->grades.addObject().put("taskId",g.getTaskId()).put("score",g.getScore())
                    .put("totalScore",g.getTotalScore()).put("outcome",g.getOutcome()));
        var points=context.putArray("knowledgePoints");
        Set<String> names=new HashSet<>();
        mastery.dashboard(new KnowledgeMasteryService.Scope(classId,studentId,null)).nodes().stream()
            .filter(m->m.stats().average()!=null).sorted(Comparator.comparing(m->m.stats().average()))
            .limit(30).forEach(m->{
                points.addObject().put("knowledgeNodeId",m.id()).put("name",m.name()).put("mastery",m.stats().average());names.add(m.name());
            });
        var video=videos.overview(new VideoInsights.Scope(classId,null,null,studentId,null,null,null,null));
        context.putObject("videos").put("meanCoverage",video.meanCoverage()).put("completed",video.completed());
        Map<Long,Map<String,Object>> availableTasks=new TreeMap<>(),availableResources=new TreeMap<>();
        var now=ExamClock.now();
        for(var t:tasks.findByClassIdAndDeletedFalse(classId)){
            if(t.getStatus()==null||"DRAFT".equals(t.getStatus())||t.getStartAt()!=null&&t.getStartAt().isAfter(now)
                    ||t.getCatalogNodeId()!=null&&!course.chapterPublished(t.getCatalogNodeId()))continue;
            availableTasks.put(t.getId(),Map.of("taskId",t.getId(),"title",t.getTaskTitle()));
        }
        for(var r:resources.findByClassIdAndDeletedFalse(classId)){
            if(r.getCatalogNodeId()!=null&&!course.chapterPublished(r.getCatalogNodeId()))continue;
            availableResources.put(r.getId(),Map.of("resourceId",r.getId(),"title",r.getResourceTitle(),"type",r.getResourceType()));
        }
        while(availableResources.size()>30)availableResources.remove(availableResources.keySet().iterator().next());
        while(availableTasks.size()>30)availableTasks.remove(availableTasks.keySet().iterator().next());
        context.set("tasks",DirectModelClient.JSON.valueToTree(availableTasks.values()));
        context.set("resources",DirectModelClient.JSON.valueToTree(availableResources.values()));
        String input;
        try{
            input=DirectModelClient.JSON.writer().with(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(DirectModelClient.JSON.convertValue(context,Map.class));
        }catch(Exception ex){throw AiErrors.invalid();}
        return history.resolve(AiScene.RECOMMENDATION,classId,studentId,studentId,AiSuggestions.digest(SYSTEM_PROMPT,input,null),()->{
            var root=AiOutput.object(router.generate(AiScene.RECOMMENDATION,SYSTEM_PROMPT,input));
            if(root.has("knowledgeNodeIds")||root.has("knowledgeNodeId"))throw AiErrors.invalid();
            var weak=AiOutput.strings(root,"weakPoints",20);
            if(!names.containsAll(weak))throw AiErrors.invalid();
            return Map.of("summary",AiOutput.text(root,"summary",1400),"priority",AiOutput.text(root,"priority",800),
                    "actions",AiOutput.strings(root,"actions",12),"weakPoints",weak,
                    "resources",checked(root,"resources","resourceId",availableResources),
                    "tasks",checked(root,"tasks","taskId",availableTasks));
        });
    }
    static List<Map<String,Object>> checked(com.fasterxml.jackson.databind.JsonNode root,String field,String key,
                                            Map<Long,Map<String,Object>> allowed){
        var result=new ArrayList<Map<String,Object>>();
        var seen=new HashSet<Long>();
        for(var node:AiOutput.array(root,field,12)){
            long id=AiOutput.id(node,key);
            if(!seen.add(id)||!allowed.containsKey(id)||node.has("url")||node.has("fileUrl"))throw AiErrors.invalid();
            var value=new LinkedHashMap<>(allowed.get(id));
            value.put("reason",AiOutput.text(node,"reason",800));result.add(value);
        }
        return result;
    }
}
