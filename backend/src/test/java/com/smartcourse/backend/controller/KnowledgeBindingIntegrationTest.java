package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.dto.ApiRequests.*;
import com.smartcourse.backend.entity.*;
import com.smartcourse.backend.repository.*;
import com.smartcourse.backend.service.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.*;

@ActiveProfiles("test")
@SpringBootTest(properties = "smart-course.catalog-editors=91")
@Transactional
class KnowledgeBindingIntegrationTest {
    private static final String AUTH = "Bearer user-91";
    @Autowired QuestionController questions;
    @Autowired ExamPaperController papers;
    @Autowired TaskController tasks;
    @Autowired ResourceController resources;
    @Autowired VideoController videos;
    @Autowired QuestionRepository bank;
    @Autowired QuestionKnowledgeRepository links;
    @Autowired ExamPaperQuestionRepository items;
    @Autowired CourseChapterRepository chapters;
    @Autowired KnowledgeGraphService graph;
    @Autowired KnowledgeUsageService usage;
    @Autowired PythonCourseService course;
    @Autowired TeachingClassRepository classes;
    @Autowired EntityManager em;

    @BeforeEach
    void teacher() { login(91L); }

    void login(Long id) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                id, null, List.of(new SimpleGrantedAuthority("ROLE_TEACHER"))));
    }

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    private Long node(int chapter, String title) {
        var form = new KnowledgeGraphService.Form();
        form.nodeName = title;
        form.catalogNodeId = chapters.findByCourseIdAndDeletedFalseOrderBySortOrderAscIdAsc(course.courseId())
                .get(chapter).getId();
        return graph.save(null, form).getId();
    }

    private Long section() {
        TeachingClass section = new TeachingClass();
        section.setCourseId(course.courseId());
        section.setTeacherId(91L);
        section.setStatus("OPEN");
        section.setSemester("测试学期");
        section.setClassName("隔离测试教学班");
        return classes.save(section).getId();
    }

    private Question create(List<Long> tags) {
        return questions.createQuestion(AUTH, new CreateQuestionRequest(null, null, "SINGLE", "循环题",
                List.of("A", "B"), "A", null, "EASY", BigDecimal.TEN, null, null, tags, 123L)).getData();
    }

    private Question edit(Long id, List<Long> tags) {
        return questions.updateQuestion(AUTH, id, new UpdateQuestionRequest(null, null, "改题干",
                null, "B", null, null, BigDecimal.ONE, null, null, tags)).getData();
    }

    private LearningTask task(Long classId, Long paperId, List<Long> tags) {
        return tasks.createTask(AUTH, new CreateTaskRequest(classId, null, null, "课堂练习",
                paperId == null ? "HOMEWORK" : "EXAM", null, null, tags, paperId, null, null,
                "ONLINE", BigDecimal.TEN, null, false, "PUBLISHED")).getData();
    }

    private ExamPaper paper(Long first, Long second) {
        return papers.createPaper(AUTH, Map.of("paperTitle", "单元测验", "questions",
                List.of(Map.of("id", first, "questionScore", 7), Map.of("id", second, "questionScore", 6)))).getData();
    }

    private void refresh() { em.flush(); em.clear(); }

    @Test
    void generatedPaperExcludesUnlinkedAndForeignClassQuestionsAndStoresOnlyMatchedQuestion() {
        Long a = node(1, "自动组卷用变量"), b = node(2, "自动组卷用条件");
        Long sectionId = section();
        Question legacy = create(List.of(a, b));
        legacy.setCourseId(null);
        legacy.setClassId(sectionId);
        Question foreign = create(List.of(a));
        TeachingClass another = classes.findById(section()).orElseThrow();
        another.setTeacherId(92L);
        foreign.setClassId(another.getId());
        Question unlinked = create(List.of(a));
        links.deleteByQuestionId(unlinked.getId());
        create(List.of(b));
        refresh();
        var missing = questions.listQuestions(AUTH, 1, 10, null, null, null, null,
                null, null, "any", true).getData();
        assertThat(missing.getRecords()).extracting(item -> item.get("id")).containsExactly(unlinked.getId());
        var onePoint = questions.generatePaper(AUTH, new GeneratePaperRequest(null, "按目标分值组卷", "RANDOM",
                BigDecimal.ONE, 45, 1, null, null, null, null, List.of(a), null, null, null, 92L)).getData();
        assertThat(papers.coverage(onePoint.getId()).getData().totalScore()).isEqualByComparingTo("1");
        var generated = questions.generatePaper(AUTH, new GeneratePaperRequest(null, "条件组卷", "RANDOM",
                BigDecimal.TEN, 45, 1, null, null, null, null, List.of(a), null, null, null, 92L)).getData();
        refresh();
        var coverage = papers.coverage(generated.getId()).getData();
        assertThat(coverage.questions()).extracting(PaperKnowledgeService.QuestionCoverage::questionId)
                .containsExactly(legacy.getId());
        assertThat(coverage.hasSnapshot()).isTrue();
        assertThat(coverage.totalScore()).isEqualByComparingTo("10");
        assertThat(coverage.knowledgeCount()).isEqualTo(2);
        assertThatThrownBy(() -> questions.getQuestion(AUTH, foreign.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void publishingADraftDefaultsOnlyUnsetTagsAndRetainsExistingDisabledAssociations() {
        Long a = node(1, "保留的停用知识点"), b = node(2, "可以发布的知识点");
        Long classId = section();
        Long historical = create(List.of(a)).getId();
        Long paperId = paper(create(List.of(b)).getId(), create(List.of(b)).getId()).getId();
        var draft = tasks.createTask(AUTH, new CreateTaskRequest(classId, null, null, "待发布",
                "EXAM", null, null, null, paperId, null, null, "ONLINE", BigDecimal.TEN, null, false, "DRAFT")).getData();
        var form = new KnowledgeGraphService.Form();
        form.status = "DISABLED";
        graph.save(a, form);
        refresh();
        var published = tasks.updateTask(AUTH, draft.getId(), new UpdateTaskRequest(null, null, null, null, null,
                null, null, null, null, null, null, null, null, "PUBLISHED")).getData();
        assertThat(KnowledgeBindingService.parse(published.getKnowledgeNodeIdsJson())).containsExactly(b);
        var edited = edit(historical, List.of(a, b));
        assertThat(edited.getKnowledgeNodeIds()).containsExactly(a, b);
        assertThat(edited.getValidKnowledgeNodeIds()).containsExactly(b);
        assertThat(edited.getInvalidKnowledgeNodeIds()).containsExactly(a);
        assertThatThrownBy(() -> create(List.of(a, b))).isInstanceOf(BusinessException.class).hasMessageContaining("停用");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedLinkValidationRollsBackInsertedQuestionAndAllRelations() {
        long original = bank.count();
        long originalLinks = links.count();
        assertThatThrownBy(() -> create(List.of())).isInstanceOf(BusinessException.class)
                .hasMessageContaining("请至少关联一个知识点");
        assertThatThrownBy(() -> create(List.of(Long.MAX_VALUE))).isInstanceOf(BusinessException.class);
        assertThat(bank.count()).isEqualTo(original);
        assertThat(links.count()).isEqualTo(originalLinks);
    }

    @Test
    void editingPreservesOmittedIdsReplacesExplicitIdsAndSupportsBatchSupplementAndSearch() {
        Long a = node(2, "循环测试甲"), b = node(3, "推导式测试乙"), c = node(2, "判断测试丙");
        Long id = create(List.of(a, b, a, c)).getId();
        Long other = create(List.of(c)).getId();
        refresh();
        assertThat(edit(id, null).getKnowledgeNodeIds()).containsExactly(a, b, c);
        refresh();
        var detail = questions.getQuestion(AUTH, id).getData();
        assertThat(detail.getScore()).isEqualByComparingTo("1");
        assertThat(detail.getKnowledgeNodeNames()).containsExactly("循环测试甲", "推导式测试乙", "判断测试丙");
        assertThat(detail.getCreatedBy()).isEqualTo(91L);
        edit(id, List.of(b, a));
        refresh();
        assertThat(links.findByQuestionId(id)).extracting(QuestionKnowledge::getNodeId).containsExactlyInAnyOrder(a, b);
        var command = new QuestionController.SupplementRequest(List.of(id, other, other), List.of(a, b, b));
        assertThat(questions.supplementKnowledge(command).getData()).containsEntry("updatedCount", 1);
        assertThat(questions.supplementKnowledge(command).getData()).containsEntry("updatedCount", 0);
        refresh();
        var result = questions.listQuestions(AUTH, 1, 1, null, "SINGLE", "EASY", "改题干",
                null, List.of(a, b), "all", false).getData();
        assertThat(result.getTotal()).isOne();
        assertThat(result.getRecords().get(0)).containsEntry("knowledgeNodeIds", List.of(b, a))
                .containsEntry("answeredCount", 0).doesNotContainKey("successRate");
        assertThat(questions.listQuestions(AUTH, 1, 1, null, null, null, null,
                null, List.of(a, c), "any", false).getData().getTotal()).isEqualTo(2L);
        assertThatThrownBy(() -> edit(id, List.of())).isInstanceOf(BusinessException.class);
    }

    @Test
    void paperUsesActualItemScoresOnceAndRetainsSnapshotsAfterEditsAndRenaming() {
        Long a = node(2, "循环覆盖测试"), b = node(3, "容器覆盖测试");
        Long first = create(List.of(a, b)).getId(), second = create(List.of(a)).getId();
        Long paperId = paper(first, second).getId();
        Long classId = section();
        edit(first, List.of(a));
        var form = new KnowledgeGraphService.Form();
        form.nodeName = "已更名的容器测试";
        graph.save(b, form);
        refresh();
        var coverage = papers.coverage(paperId).getData();
        assertThat(coverage.hasSnapshot()).isTrue();
        assertThat(coverage.questionCount()).isEqualTo(2);
        assertThat(coverage.totalScore()).isEqualByComparingTo("13");
        assertThat(coverage.chapterIds()).hasSize(2);
        assertThat(coverage.knowledgeCount()).isEqualTo(2);
        assertThat(coverage.unlinkedQuestionCount()).isZero();
        assertThat(coverage.nodes()).extracting(PaperKnowledgeService.NodeCoverage::questionCount).containsExactly(2, 1);
        assertThat(coverage.nodes().get(1).nodeName()).isEqualTo("已更名的容器测试");
        assertThat(coverage.questions().get(0).knowledgeNodeIds()).containsExactly(a, b);
        var assigned = task(classId, paperId, null);
        assertThat(KnowledgeBindingService.parse(assigned.getKnowledgeNodeIdsJson())).containsExactly(a, b);
        var secondWindow = java.time.LocalDateTime.now().minusMinutes(30);
        var manual = tasks.createTask(AUTH, new CreateTaskRequest(classId, null, null, "第二时段",
                "EXAM", null, null, List.of(a), paperId, secondWindow, secondWindow.plusHours(3),
                "ONLINE", BigDecimal.valueOf(13), null, false, "PUBLISHED")).getData();
        assertThat(KnowledgeBindingService.parse(manual.getKnowledgeNodeIdsJson())).containsExactly(a);
        refresh();
        assertThat(tasks.listTasks(AUTH, classId, null, null, null, 1, 20, List.of(b)).getData().getTotal()).isEqualTo(2);
        assertThat(usage.lookup(course.courseId(), List.of(b)).get(b).counts())
                .isEqualTo(new KnowledgeUsageService.Counts(0, 0, 2, 1));
        form.status = "DISABLED";
        graph.save(b, form);
        assertThat(papers.coverage(paperId).getData().knowledgeCount()).isEqualTo(2);
        assertThatThrownBy(() -> task(classId, paperId, null)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("停用");
    }

    @Test
    void legacyPaperDoesNotInventHistoricalCoverageOrPermitNewPublication() {
        Long a = node(2, "旧卷测试");
        Long paperId = paper(create(List.of(a)).getId(), create(List.of(a)).getId()).getId();
        items.findByPaperIdOrderBySortOrderAsc(paperId).forEach(item -> item.setKnowledgeNodeIdsJson(null));
        refresh();
        var coverage = papers.coverage(paperId).getData();
        assertThat(coverage.hasSnapshot()).isFalse();
        assertThat(coverage.nodes().get(0).questionCount()).isEqualTo(2);
        Long classId = section();
        assertThatThrownBy(() -> task(classId, paperId, null)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("缺少知识点快照");
    }

    @Test
    void resourceVideoAndHomeworkPersistDeduplicatedLinksAndOmittedEditsPreserveThem() {
        Long a = node(4, "函数关联测试"), b = node(4, "返回值关联测试"), classId = section();
        List<Long> tags = List.of(a, b, b);
        var pdf = new MockMultipartFile("file", "lesson.pdf", "application/pdf", "test".getBytes());
        var mp4 = new MockMultipartFile("file", "lesson.mp4", "video/mp4", "test".getBytes());
        Long pdfId = resources.createResource(AUTH, classId, null, null, "讲义", "PDF", null, tags, true, pdf).getData().getId();
        Long videoId = videos.uploadVideo(mp4, classId, null, "视频", null, null, 30, 0, tags).getData().getId();
        Long taskId = task(classId, null, tags).getId();
        create(List.of(a)); create(List.of(a));
        Long first = create(List.of(a, b)).getId();
        Long second = create(List.of(b)).getId();
        paper(first, second);
        refresh();
        resources.updateResource(AUTH, pdfId, new UpdateResourceRequest("新讲义", null, null, null, null,
                null, null, null, null, null));
        videos.updateVideo(videoId, Map.of("title", "修改视频名称"));
        tasks.updateTask(AUTH, taskId, new UpdateTaskRequest(null, "新标题", null, null, null, null, null,
                null, null, null, null, null, null, null));
        refresh();
        assertThat(KnowledgeBindingService.parse(resources.getResource(AUTH, pdfId).getData().getKnowledgeNodeIdsJson()))
                .containsExactly(a, b);
        assertThat(KnowledgeBindingService.parse(videos.getVideo(videoId).getData().getKnowledgeNodeIdsJson()))
                .containsExactly(a, b);
        assertThat(KnowledgeBindingService.parse(tasks.getTask(taskId).getData().getKnowledgeNodeIdsJson()))
                .containsExactly(a, b);
        assertThat(usage.lookup(course.courseId(), List.of(a)).get(a).counts())
                .isEqualTo(new KnowledgeUsageService.Counts(3, 2, 1, 1));
        login(92L);
        assertThat(usage.lookup(course.courseId(), List.of(a)).get(a).counts())
                .isEqualTo(new KnowledgeUsageService.Counts(0, 0, 0, 0));
        assertThatThrownBy(() -> questions.supplementKnowledge(new QuestionController.SupplementRequest(
                List.of(first), List.of(b)))).isInstanceOf(BusinessException.class);
    }
}
