package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.*;
import java.time.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Server-owned notice acknowledgement and one-time idempotency key service. */
@Service
@Transactional(readOnly = true)
public class PersonalFilePrivacyNoticeService {
 private final PrivacyNoticeRepository notices; private final PrivacyNoticeAcknowledgementRepository acknowledgements; private final EmployeeRepository employees; private final CurrentEmployeeResolver current; private final RbacSecurity rbac; private final Clock clock;
 @Autowired
 public PersonalFilePrivacyNoticeService(PrivacyNoticeRepository notices, PrivacyNoticeAcknowledgementRepository acknowledgements, EmployeeRepository employees, CurrentEmployeeResolver current, RbacSecurity rbac) { this(notices, acknowledgements, employees, current, rbac, Clock.systemUTC()); }
 PersonalFilePrivacyNoticeService(PrivacyNoticeRepository notices, PrivacyNoticeAcknowledgementRepository acknowledgements, EmployeeRepository employees, CurrentEmployeeResolver current, RbacSecurity rbac, Clock clock) { this.notices=notices; this.acknowledgements=acknowledgements; this.employees=employees; this.current=current; this.rbac=rbac; this.clock=clock; }
 public PersonalFilePrivacyNoticeResponse active() { PrivacyNotice n=activeNotice(); return new PersonalFilePrivacyNoticeResponse(n.getCode(),n.getVersion(),n.getNoticeText(),n.getContactText(),n.getEffectiveFrom()); }
 @Transactional public PersonalFilePrivacyAcknowledgementResponse acknowledge(Authentication authentication, Long subjectId, SecurityAdmissionSource source) { Long actorId=current.currentEmployeeId(authentication); authorize(authentication, actorId, subjectId); Instant now=Instant.now(clock); PrivacyNotice n=activeNotice(); Employee actor=employees.findById(actorId).orElseThrow(()->new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED")); Employee subject=employees.findById(subjectId).orElseThrow(()->new BusinessRuleViolationException("EMPLOYEE_NOT_FOUND")); UUID id=UUID.randomUUID(); acknowledgements.save(new PrivacyNoticeAcknowledgement(n,actor,subject,id,source.name(),now)); return new PersonalFilePrivacyAcknowledgementResponse(id,n.getVersion()); }
 @Transactional(propagation=Propagation.REQUIRES_NEW) public void requireAndConsume(Authentication authentication, Long subjectId, UUID acknowledgementId, SecurityAdmissionSource source) { if(acknowledgementId==null) throw new BusinessRuleViolationException("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_REQUIRED"); Long actorId=current.currentEmployeeId(authentication); authorize(authentication,actorId,subjectId); PrivacyNoticeAcknowledgement ack=acknowledgements.findByCorrelationId(acknowledgementId).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_INVALID")); if(!ack.matches(actorId,subjectId,source.name(),Instant.now(clock))) throw new BusinessRuleViolationException("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_INVALID_OR_REPLAYED"); ack.consume(Instant.now(clock)); }
 private PrivacyNotice activeNotice(){ return notices.findActive(Instant.now(clock)).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_PRIVACY_NOTICE_UNAVAILABLE")); }
 private void authorize(Authentication a, Long actor, Long subject) { if(actor==null||subject==null) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED"); if(!actor.equals(subject)&&!rbac.hasPermissionInScope(a,RbacPermission.PERSONAL_FILE_UPLOAD,subject)) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED"); }
}
