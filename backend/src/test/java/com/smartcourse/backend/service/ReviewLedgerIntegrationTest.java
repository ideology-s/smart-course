package com.smartcourse.backend.service;
import com.smartcourse.backend.entity.*;
import com.smartcourse.backend.controller.GradingController;
import com.smartcourse.backend.repository.*;
import com.smartcourse.backend.common.BusinessException;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ReviewLedgerIntegrationTest {
    @Autowired TeachingClassRepository classes;
    @Autowired ClassStudentRepository members;
    @Autowired PythonCourseService course;
    @Autowired GradingDesk desk;
    @Autowired GradingController controller;
    @Autowired ReviewLedger ledger;
    @Autowired LearningTaskRepository tasks;
    @Autowired GradingBatch batch;
    private LearningTask task;
    private TaskSubmission submission;
    private long tid,id,sid;
    private void login(long user,String role){
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,null,
            List.of(new SimpleGrantedAuthority("ROLE_"+role))));
    }
    @BeforeEach void setup(){
        login(9301,"TEACHER");
        sid=9302;
        var tc=new TeachingClass();
        tc.setTeacherId(9301L);tc.setCourseId(course.courseId());tc.setClassName("验证班");
        tc.setStatus("OPEN");tc.setSemester("春季");tc.setCourseInfoJson("{}");
        long cid=classes.save(tc).getId();
        var m=new ClassStudent();m.setClassId(cid);m.setStudentId(sid);m.setStatus("ACTIVE");m.setJoinedAt(ExamClock.now());members.save(m);
        task=new LearningTask();task.setCreatorId(9301L);task.setClassId(cid);task.setTaskType("HOMEWORK");
        task.setTaskTitle("数据清洗");task.setTotalScore(BigDecimal.valueOf(50));task.setSubmitMethod("TEXT");
        task.setStatus("PUBLISHED");task.setScoreComponent("作业");task.setAllowLateSubmit(false);
        tid=tasks.save(task).getId();
        submission=new TaskSubmission();submission.setTaskId(tid);submission.setStudentId(sid);
        submission.setStatus("SUBMITTED");submission.setSubmitText("清洗数据");submission.setSubmitAt(ExamClock.now().withNano(0));
        id=desk.submissions.saveAndFlush(submission).getId();
    }
    @AfterEach void logout(){SecurityContextHolder.clearContext();}
    private long suggestion(){
        var w=desk.read(tid,id);
        var value=GradingRules.report(GradingRulesTest.reportJson(),w.input().rubric(),w.input().max(),w.input().blocks(),Map.of(),"正文");
        return ledger.add(task,id,sid,"SUGGESTED",Map.of("version",w.version(),"submittedAt",w.occurrence(),
            "rubric",w.input().rubric(),"value",value)).getId();
    }
    private GradingDesk.Review review(Long advice,BigDecimal score){
        return new GradingDesk.Review(desk.read(tid,id).revision(),advice,Map.of(),score,"教师评语",null,false,null,null);
    }
    @Test void reuseDraftRejectAndResubmit(){
        long first=suggestion();
        assertEquals(first,desk.advice(tid,id,false,false).get("suggestionId"));
        assertEquals(1,batch.preview(tid,new GradingBatch.Selection(List.of(id),null)).reused());
        var draft=review(first,null);
        controller.review(tid,id,"draft",draft);
        assertNotNull(desk.details(tid,id).get("draft"));
        assertThrows(BusinessException.class,()->controller.review(tid,id,"rejected",draft));
        assertNull(submission.getScore());
        controller.review(tid,id,"rejected",review(first,null));
        assertTrue(desk.advice(tid,id,true,false).isEmpty());
        suggestion();submission.setSubmitText("修订后的正文");desk.submissions.saveAndFlush(submission);
        assertTrue(desk.advice(tid,id,true,false).isEmpty());
        assertEquals("STALE",desk.details(tid,id).get("state"));
    }
    @Test void manualConfirmationRequiresCurrentTeacher(){
        var mark=review(null,BigDecimal.TEN);
        login(9303,"TEACHER");
        assertThrows(BusinessException.class,()->desk.details(tid,id));
        login(sid,"STUDENT");
        assertThrows(BusinessException.class,()->desk.details(tid,id));
        login(9301,"TEACHER");
        controller.review(tid,id,"confirmed",mark);
        assertEquals(0,submission.getScore().compareTo(BigDecimal.TEN));
        assertEquals("教师评语",submission.getTeacherComment());
        assertThrows(BusinessException.class,()->controller.review(tid,id,"confirmed",mark));
    }
    @Test void batchRejectsDuplicatesAndInvalidPreview(){
        assertThrows(BusinessException.class,()->batch.preview(tid,new GradingBatch.Selection(List.of(id,id),null)));
        assertThrows(BusinessException.class,()->batch.start(tid,new GradingBatch.Selection(List.of(id),"stale")));
    }
}
