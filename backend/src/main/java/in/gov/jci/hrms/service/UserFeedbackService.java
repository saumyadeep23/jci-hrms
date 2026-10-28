package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.UserFeedbackRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Sends feedback directly by email; no feedback entity, repository or persistent evidence store. */
@Service
public class UserFeedbackService {
    public static final long MAX_ATTACHMENT_BYTES = 2 * 1024 * 1024;
    private static final String SUPPORT_EMAIL = "saumyadeep@jcimail.in";
    private static final Map<String, String> TYPES = Map.of(
            "image/jpeg", "jpg", "image/png", "png", "image/gif", "gif", "image/webp", "webp",
            "video/mp4", "mp4", "video/webm", "webm", "video/quicktime", "mov");
    private final EmailService emailService;

    public UserFeedbackService(EmailService emailService) { this.emailService = emailService; }

    public void submit(UserFeedbackRequest request, MultipartFile attachment) {
        byte[] evidence = null;
        String type = null;
        if (attachment != null && !attachment.isEmpty()) {
            if (attachment.getSize() > MAX_ATTACHMENT_BYTES)
                throw new BusinessRuleViolationException("Evidence must not exceed 2 MB.");
            type = attachment.getContentType();
            if (type == null || !TYPES.containsKey(type))
                throw new BusinessRuleViolationException("Attach a JPG, PNG, GIF, WebP, MP4, WebM or MOV file.");
            try (var input = attachment.getInputStream()) { evidence = input.readNBytes((int) MAX_ATTACHMENT_BYTES + 1); }
            catch (IOException ex) { throw new BusinessRuleViolationException("The evidence could not be read. Please attach it again."); }
            if (evidence.length > MAX_ATTACHMENT_BYTES)
                throw new BusinessRuleViolationException("Evidence must not exceed 2 MB.");
            if (!matchesType(evidence, type))
                throw new BusinessRuleViolationException("The evidence content does not match its image or video type.");
        }
        if (emailService instanceof LoggingEmailService)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Feedback email is currently unavailable. Please try again later.");
        String body = "<h2>HRMS user feedback</h2>"
                + field("Name", request.name()) + field("Email", request.email())
                + field("Mobile number", request.mobile()) + field("Module", request.module())
                + field("Function", request.function()) + field("Issue description", request.description())
                + "<p>This feedback has been emailed to the sender and HRMS support.</p>";
        try {
            send(SUPPORT_EMAIL, body, evidence, type);
            if (!SUPPORT_EMAIL.equalsIgnoreCase(request.email().trim()))
                send(request.email().trim(), body, evidence, type);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Feedback could not be delivered to both recipients. Please try again later.");
        }
    }

    private void send(String to, String body, byte[] evidence, String type) {
        if (evidence == null) emailService.send(to, "HRMS user feedback", body);
        else emailService.sendWithAttachment(to, "HRMS user feedback", body, evidence, "evidence." + TYPES.get(type), type);
    }
    private static String field(String label, String value) {
        return "<p><strong>" + label + ":</strong><br>" + HtmlUtils.htmlEscape(value.trim()).replace("\n", "<br>") + "</p>";
    }
    private static boolean matchesType(byte[] data, String type) {
        String header = new String(data, 0, Math.min(data.length, 16), StandardCharsets.ISO_8859_1);
        return switch (type) {
            case "image/jpeg" -> data.length >= 3 && (data[0] & 255) == 255 && (data[1] & 255) == 216 && (data[2] & 255) == 255;
            case "image/png" -> header.startsWith("\u0089PNG\r\n\u001a\n");
            case "image/gif" -> header.startsWith("GIF87a") || header.startsWith("GIF89a");
            case "image/webp" -> header.startsWith("RIFF") && header.length() >= 12 && header.substring(8, 12).equals("WEBP");
            case "video/mp4", "video/quicktime" -> header.length() >= 12 && header.substring(4, 8).equals("ftyp");
            case "video/webm" -> data.length >= 4 && (data[0] & 255) == 26 && (data[1] & 255) == 69 && (data[2] & 255) == 223 && (data[3] & 255) == 163;
            default -> false;
        };
    }
}
