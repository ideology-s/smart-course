package com.smartcourse.backend.service;

import com.smartcourse.backend.common.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pure offline contract checks. The fake gateway has no HTTP client. */
class DifyReportSmokeTest {
    private static final class Capture extends DifyGatewayService {
        private final String quote;
        int attempts;
        Map<String, Object> payload;

        Capture(String quote) {
            super(null);
            this.quote = quote;
        }

        @Override
        public String runWorkflow(String base, String key, Map<String, Object> inputs) {
            assertEquals("http://127.0.0.1/v1", base);
            attempts++;
            payload = inputs;
            var dimensions = GradingRules.CODES.stream().map(code -> Map.of(
                    "dimensionCode", code, "score", 80, "reason", "边界清晰",
                    "strengths", "有空列表测试", "issues", "无", "improvement", "无", "evidence", quote)).toList();
            return ReviewLedger.encode(Map.of(
                    "dimensions", dimensions, "overallComment", "覆盖了零和重复值",
                    "knowledgePoints", List.of(Map.of("knowledgeNodeId", 1, "coverageStatus", "CORRECT",
                            "suggestion", "换一组数据再验证", "evidence", "列表推导式筛选正数")),
                    "strengths", List.of(), "issues", List.of(), "improvements", List.of(), "reviewFlags", List.of()));
        }
    }

    @Test void exportedInputsMatchTheSingleProductionRequest() {
        var input = DifyReportSmoke.sample();
        var capture = new Capture("空列表返回零");
        var result = DifyReportSmoke.engine("offline", capture).run(input);
        assertEquals(1, capture.attempts);
        assertEquals(DifyReportSmoke.inputs(input), capture.payload);
        assertNull(input.file());
        assertEquals(new BigDecimal("40.00"), DifyReportSmoke.verify(input, result));
    }

    @Test void unverifiedEvidenceDoesNotCauseAnotherRequest() {
        var capture = new Capture("虚构的实验结果");
        var engine = DifyReportSmoke.engine("offline", capture);
        var error = assertThrows(BusinessException.class, () -> engine.run(DifyReportSmoke.sample()));
        assertEquals(502, error.getCode());
        assertEquals(1, capture.attempts);
    }
}
