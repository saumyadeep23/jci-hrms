package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.IncrementBatchProcessRequest;
import in.gov.jci.hrms.dto.IncrementBatchProcessResponse;
import in.gov.jci.hrms.service.IncrementProcessingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(IncrementController.class)
@Import(WebMvcSecuritySliceConfig.class)
class IncrementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private IncrementProcessingService incrementProcessingService;

    @Test
    @WithMockUser(roles = "HR_ADMIN_PERS")
    void processBatch_withPersonnelAdminRole_returnsOk() throws Exception {
        when(incrementProcessingService.processBatch(any()))
                .thenReturn(new IncrementBatchProcessResponse(1, 0, List.of()));

        mockMvc.perform(post("/api/v1/increments/process-batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processedCount").value(1));
    }

    @Test
    @WithMockUser(roles = "HR_MAKER_PERS")
    void processBatch_withPersonnelMakerRole_isForbidden() throws Exception {
        mockMvc.perform(post("/api/v1/increments/process-batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request())))
                .andExpect(status().isForbidden());
    }

    private IncrementBatchProcessRequest request() {
        return new IncrementBatchProcessRequest(List.of(1L), "INC/2026/001", LocalDate.of(2026, 9, 1), null);
    }
}
