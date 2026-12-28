package com.smartcourse.backend.service;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import static com.smartcourse.backend.service.GradingRules.*;
import static com.smartcourse.backend.service.ReviewLedger.*;

/** The same request builder and parser are used by production, loopback tests and the opt-in smoke. */
@Service
public class GradingEngine {
    final AiRouter router;
    public GradingEngine(AiRouter router){this.router=router;}
    record Input(AiScene scene,String prompt,String context,Rubric rubric,BigDecimal max,
                 List<AiDocuments.Block> blocks,Map<Long,String> nodes,String scope,
                 List<QuestionInput> questions,AiDocuments.FileInput file,boolean local){}
    record Result(Map<String,Object> value,AiRouter.Meter meter){}
    static Input reportInput(String title,String requirement,Rubric r,BigDecimal max,Map<Long,String> nodes,
                             List<AiDocuments.Block> blocks,AiDocuments.FileInput file){
        var data=new LinkedHashMap<String,Object>();
        data.put("taskTitle",title);data.put("requirement",requirement);data.put("totalScore",max);
        data.put("requirements",r.requirements());data.put("reference",r.reference());data.put("deductions",r.deductions());
        data.put("weights",r.weights());data.put("knowledgePoints",nodes.entrySet().stream().map(e->
            Map.of("knowledgeNodeId",e.getKey(),"name",e.getValue())).toList());
        String range=(file==null?"提交正文":"提交正文及附件可提取文字")+" · "+blocks.size()+" 处";
        data.put("analysisScope",range);data.put("submitText",blocks);
        return new Input(AiScene.HOMEWORK,REPORT,encode(data),r,max,blocks,nodes,range,List.of(),file,false);
    }
    static Input examInput(List<QuestionInput> questions,Rubric r,BigDecimal max){
        var toMark=questions.stream().filter(q->!q.studentAnswer().isBlank()).toList();
        var data=Map.of("questions",toMark,"requirements",r.requirements(),"deductions",r.deductions(),"reference",r.reference());
        return new Input(AiScene.EXAM,SHORT,encode(data),r,max,List.of(),Map.of(),"主观题静态评阅",questions,null,toMark.isEmpty());
    }
    String provider(Input in){return in.local()?"LOCAL":router.provider(in.scene()).name();}
    String model(Input in){return in.local()?"empty":router.model(in.scene(),router.provider(in.scene()));}
    Result run(Input in){return run(in,m->{});}
    Result run(Input in,java.util.function.Consumer<AiRouter.Meter> usage){
        AiRouter.Meter[] meter={new AiRouter.Meter(provider(in),model(in),0,null)};
        var upload=router.provider(in.scene())==AiRouter.Provider.DIFY?in.file():null;
        String prompt=in.prompt()+(router.provider(in.scene())==AiRouter.Provider.GEMINI?"":"\n仅输出符合以下结构的 JSON "+in.scene().schema);
        String response=in.local()?null:router.generate(in.scene(),prompt,in.context(),upload,null,m->{meter[0]=m;usage.accept(m);});
        var value=in.scene()==AiScene.EXAM?exam(response,in.questions()):
                report(response,in.rubric(),in.max(),in.blocks(),in.nodes(),in.scope());
        return new Result(value,meter[0]);
    }
}
