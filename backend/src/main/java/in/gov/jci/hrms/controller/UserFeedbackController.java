package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.UserFeedbackRequest;
import in.gov.jci.hrms.exception.TooManyAttemptsException;
import in.gov.jci.hrms.security.ClientIpResolver;
import in.gov.jci.hrms.security.auth.AuthRateLimiter;
import in.gov.jci.hrms.service.UserFeedbackService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.time.Duration;

@RestController
@RequestMapping("/api/public/feedback")
public class UserFeedbackController {
    private final UserFeedbackService service;
    private final AuthRateLimiter rateLimiter;
    public UserFeedbackController(UserFeedbackService service, AuthRateLimiter rateLimiter) {
        this.service = service;
        this.rateLimiter = rateLimiter;
    }
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> submit(@Valid @ModelAttribute UserFeedbackRequest request,
            @RequestParam(required = false) MultipartFile attachment, HttpServletRequest httpRequest) {
        String key = rateLimiter.windowedKey("user-feedback", ClientIpResolver.resolve(httpRequest), Duration.ofHours(1));
        if (!rateLimiter.tryAcquire(key, 5)) throw new TooManyAttemptsException();
        service.submit(request, attachment);
        return ResponseEntity.noContent().build();
    }
}
