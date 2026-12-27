package com.smartcourse.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "question")
public class Question extends BaseEntity {

    @Column(name = "class_id")
    private Long classId;

    @Column(name = "catalog_node_id")
    private Long catalogNodeId;

    @Column(name = "question_type", nullable = false, length = 32)
    private String questionType;

    @Column(name = "stem", nullable = false, columnDefinition = "text")
    private String stem;

    @Column(name = "options_json", columnDefinition = "json")
    private String optionsJson;

    @Column(name = "answer_json", columnDefinition = "json")
    private String answerJson;

    @Column(name = "analysis", columnDefinition = "text")
    private String analysis;

    @Column(name = "difficulty", nullable = false, length = 32)
    private String difficulty;

    @Column(name = "score", nullable = false, precision = 6, scale = 2)
    private BigDecimal score;

    @Column(name = "coding_language", length = 32)
    private String codingLanguage;

    @Column(name = "judge_config_json", columnDefinition = "json")
    private String judgeConfigJson;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    public Long getClassId() {
        return classId;
    }

    public void setClassId(Long classId) {
        this.classId = classId;
    }

    public Long getCatalogNodeId() {
        return catalogNodeId;
    }

    public void setCatalogNodeId(Long catalogNodeId) {
        this.catalogNodeId = catalogNodeId;
    }

    public String getQuestionType() {
        return questionType;
    }

    public void setQuestionType(String questionType) {
        this.questionType = questionType;
    }

    public String getStem() {
        return stem;
    }

    public void setStem(String stem) {
        this.stem = stem;
    }

    public String getOptionsJson() {
        return optionsJson;
    }

    public void setOptionsJson(String optionsJson) {
        this.optionsJson = optionsJson;
    }

    public String getAnswerJson() {
        return answerJson;
    }

    public void setAnswerJson(String answerJson) {
        this.answerJson = answerJson;
    }

    public String getAnalysis() {
        return analysis;
    }

    public void setAnalysis(String analysis) {
        this.analysis = analysis;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(String difficulty) {
        this.difficulty = difficulty;
    }

    public BigDecimal getScore() {
        return score;
    }

    public void setScore(BigDecimal score) {
        this.score = score;
    }

    public String getCodingLanguage() {
        return codingLanguage;
    }

    public void setCodingLanguage(String codingLanguage) {
        this.codingLanguage = codingLanguage;
    }

    public String getJudgeConfigJson() {
        return judgeConfigJson;
    }

    public void setJudgeConfigJson(String judgeConfigJson) {
        this.judgeConfigJson = judgeConfigJson;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }
}
