package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.UserFeedbackRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class UserFeedbackServiceTest {
    private final EmailService email = mock(EmailService.class);
    private final UserFeedbackService service = new UserFeedbackService(email);
    private final UserFeedbackRequest request = new UserFeedbackRequest("Asha <script>", "asha@example.com", "9876543210", "Leave", "Apply", "Issue <b>details</b>");

    @Test void sendsToSupportAndUserWithoutAttachmentAndEscapesHtml() {
        service.submit(request, null);
        verify(email).send(eq("saumyadeep@jcimail.in"), eq("HRMS user feedback"), contains("Asha &lt;script&gt;"));
        verify(email).send(eq("asha@example.com"), eq("HRMS user feedback"), contains("Issue &lt;b&gt;details&lt;/b&gt;"));
    }
    @Test void sendsEvidenceToBothRecipientsWithSafeFilename() {
        byte[] png = new byte[]{(byte)137, 80, 78, 71, 13, 10, 26, 10};
        service.submit(request, new MockMultipartFile("attachment", "../../unsafe.png", "image/png", png));
        verify(email).sendWithAttachment(eq("saumyadeep@jcimail.in"), anyString(), anyString(), eq(png), eq("evidence.png"), eq("image/png"));
        verify(email).sendWithAttachment(eq("asha@example.com"), anyString(), anyString(), eq(png), eq("evidence.png"), eq("image/png"));
    }
    @Test void enforcesSizeBoundary() {
        byte[] png = new byte[(int)UserFeedbackService.MAX_ATTACHMENT_BYTES];
        System.arraycopy(new byte[]{(byte)137, 80, 78, 71, 13, 10, 26, 10}, 0, png, 0, 8);
        service.submit(request, new MockMultipartFile("attachment", "e.png", "image/png", png));
        clearInvocations(email);
        assertThatThrownBy(() -> service.submit(request, new MockMultipartFile("attachment", "e.png", "image/png", new byte[png.length + 1])))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("2 MB");
        verifyNoInteractions(email);
    }
    @Test void rejectsUnsupportedOrDisguisedFilesBeforeSending() {
        for (String type : new String[]{"image/svg+xml", "application/pdf", "image/png"}) {
            assertThatThrownBy(() -> service.submit(request, new MockMultipartFile("attachment", "e.png", type, "<script>bad</script>".getBytes())))
                    .isInstanceOf(BusinessRuleViolationException.class);
        }
        verifyNoInteractions(email);
    }
    @Test void mailFailureDoesNotReportSuccess() {
        doThrow(new IllegalStateException("SMTP unavailable")).when(email).send(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> service.submit(request, null)).isInstanceOf(ResponseStatusException.class);
    }
    @Test void disabledMailProviderDoesNotReportSuccess() {
        assertThatThrownBy(() -> new UserFeedbackService(new LoggingEmailService()).submit(request, null))
                .isInstanceOf(ResponseStatusException.class);
    }
}
