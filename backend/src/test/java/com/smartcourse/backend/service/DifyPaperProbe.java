package com.smartcourse.backend.service;

import com.smartcourse.backend.entity.Question;
import java.math.BigDecimal;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.mock.env.MockEnvironment;

final class DifyPaperProbe {
    private DifyPaperProbe() {}

    /** Explicit, synthetic-only smoke test for the configured local paper app. No DB or other scenes. */
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !"--focus-once".equals(args[0])) return;
        var key = System.getenv("SMART_COURSE_DIFY_PAPER_GENERATE_WORKFLOW_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("PAPER_KEY_MISSING");
        var env = new MockEnvironment().withProperty("ai.provider","DIFY")
                .withProperty("dify.base-url","http://127.0.0.1/v1").withProperty("dify.paper-generate-workflow-key",key);
        var gateway = new DifyGatewayService(HttpClient.newBuilder().proxy(ProxySelector.of(null))
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build());
        var identity = new ClassAccess(null,null,null) {
            @Override public Long userId() { return 91001L; }
        };
        var router = new AiRouter(env,identity,gateway,null);
        System.out.println("PAPER CLASS_WEAKNESS " + run(router));
        System.out.println("PAPER TEACHER_FOCUS " + run(router, new AiPaperFocus(
                AiPaperFocus.Mode.TEACHER_FOCUS,"侧重函数定义与返回值",List.of())));
    }

    static String run(AiRouter router) throws Exception {
        return run(router, new AiPaperFocus(AiPaperFocus.Mode.CLASS_WEAKNESS, "重点考查切片步长",List.of(
                new KnowledgeMasteryService.WeakPoint(12L,"列表切片",BigDecimal.valueOf(40),10,7,false))));
    }

    private static String run(AiRouter router,AiPaperFocus focus) throws Exception {
        if (router.provider(AiScene.PAPER) != AiRouter.Provider.DIFY) {
            throw new IllegalStateException("PAPER_DIFY_REQUIRED");
        }
        List<Question> candidates = List.of(
                question(101, "single", "easy", "Python 中哪个关键字用于定义函数？", 11),
                question(102, "single", "easy", "Python 列表切片 s[::2] 的步长是多少？", 12),
                question(103, "fill", "medium", "Python 函数没有显式 return 时的返回值是____。", 11),
                question(104, "fill", "medium", "Python 表达式 [1, 3, 5, 7][-3:-1] 的结果是____。", 12));
        Map<String, Object> rules = Map.of(
                "paperTitle", "Python 函数与列表切片练习",
                "durationMinutes", 10,
                "totalScore", 20,
                "questionTypeCounts", Map.of("single", 1, "fill", 1),
                "difficultyRatios", Map.of("easy", 0.5, "medium", 0.5, "hard", 0),
                "knowledgeNodeIds", List.of());

        // Reuse the production prompt, context and validators without entering the save transaction.
        var plan = AiPaperPlan.prepare(focus,candidates,new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(rules),
                List.of());
        if (plan.minPriorityCount() != 2) throw new IllegalStateException("PAPER_FOCUS_MISMATCH");
        var input = AiPaperGenerateService.buildPaperInput(rules,plan);
        var result = AiOutput.object(router.generate(AiScene.PAPER, input.prompt(), input.context()));
        AiOutput.text(result, "paperTitle", 120);
        if (AiOutput.id(result, "durationMinutes") != 10) {
            throw new IllegalStateException("PAPER_DURATION_MISMATCH");
        }
        var selected = AiPaperGenerateService.parseSelectedQuestions(result, candidates);
        AiPaperGenerateService.validate(rules, selected, candidates);
        plan.check(selected);
        var total = selected.stream().map(AiPaperGenerateService.SelectedQuestion::questionScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return "questions=" + selected.size() + " total=" + total.toPlainString()
                + " ids=" + selected.stream().map(AiPaperGenerateService.SelectedQuestion::questionId).toList();
    }

    private static Question question(long id, String type, String difficulty, String stem, long nodeId) {
        var question = new Question();
        question.setId(id);
        question.setQuestionType(type.toUpperCase(java.util.Locale.ROOT));
        question.setDifficulty(difficulty.toUpperCase(java.util.Locale.ROOT));
        question.setStem(stem);
        question.setScore(BigDecimal.TEN);
        question.displayKnowledge(List.of(nodeId), List.of(nodeId == 11 ? "函数" : "列表切片"), List.of(nodeId), List.of());
        return question;
    }
}
