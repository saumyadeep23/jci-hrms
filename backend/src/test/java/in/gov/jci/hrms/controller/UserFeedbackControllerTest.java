package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.auth.AuthRateLimiter;
import in.gov.jci.hrms.service.UserFeedbackService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class UserFeedbackControllerTest {
    private MockHttpServletRequestBuilder valid() {
        return multipart("/api/public/feedback").param("name", "Asha").param("email", "asha@example.com")
                .param("mobile", "9876543210").param("module", "Leave").param("function", "Apply").param("description", "Unable to submit");
    }
    @Test void acceptsPublicMultipartFormWithoutEvidence() throws Exception {
        var service = mock(UserFeedbackService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new UserFeedbackController(service, new AuthRateLimiter())).build();
        mvc.perform(valid()).andExpect(status().isNoContent());
        verify(service).submit(argThat(r -> r.email().equals("asha@example.com") && r.function().equals("Apply")), isNull());
    }
    @Test void rejectsMissingFieldsAndInvalidEmailBeforeSending() throws Exception {
        var service = mock(UserFeedbackService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new UserFeedbackController(service, new AuthRateLimiter())).build();
        mvc.perform(multipart("/api/public/feedback").param("email", "invalid")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
