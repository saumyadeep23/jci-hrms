package in.gov.jci.hrms.security;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.ExternalOfficerService;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.context.annotation.Configuration;

/** Live tenure enforcement also applies to JWTs issued before an officer relinquished charge. */
public class ExternalOfficerAccessInterceptor implements HandlerInterceptor {
    private final EmployeeRepository employees;
    private in.gov.jci.hrms.repository.TourRequestRepository tours;
    @org.springframework.beans.factory.annotation.Autowired
    public void setTours(in.gov.jci.hrms.repository.TourRequestRepository tours) { this.tours=tours; }
    public ExternalOfficerAccessInterceptor(EmployeeRepository employees) { this.employees=employees; }
    @Override
    public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) throws Exception {
        Long id=SecurityUtils.currentEmployeeId(SecurityContextHolder.getContext().getAuthentication());
        if(id==null) return true;
        var employee=employees.findById(id).orElse(null);
        if(employee==null || !employee.isExternalOfficer()) return true;
        String path=request.getRequestURI();
        if(path.startsWith("/api/auth/")) return true;
        if(path.startsWith("/api/attendance/identity/") && !"GET".equals(request.getMethod())) {
            response.setStatus(403); response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"Biometric registration is not applicable to external officers.\"}"); return false;
        }
        boolean active=employee.hasActiveExternalCharge(ExternalOfficerService.today());
        if(!active) {
            String ownClaims="/api/v1/travel-claims/portal/employee/"+employee.getEmployeeCode();
            boolean ownClaim=path.equals(ownClaims) || path.startsWith(ownClaims+"/");
            boolean ownProfile="GET".equals(request.getMethod()) && (path.equals("/api/employees/"+id) || path.equals("/api/v1/employees/"+id));
            boolean ownEntitlement="GET".equals(request.getMethod()) && (path.equals("/api/v1/self-service/tada-entitlement/mine") || path.equals("/api/v1/master/states") || path.equals("/api/tours/mine"));
            boolean ownTour=false;
            var match=java.util.regex.Pattern.compile("^/api/tours/(\\d+)(/travel-claim|/documents/[^/]+)?$").matcher(path);
            if(tours!=null && match.matches() && ("GET".equals(request.getMethod()) || "POST".equals(request.getMethod()) && "/travel-claim".equals(match.group(2)))) {
                ownTour=tours.findById(Long.valueOf(match.group(1))).map(t->t.getEmployee().getId().equals(id)).orElse(false);
            }
            if(!employee.hasExternalReimbursementAccess(ExternalOfficerService.today()) || (!ownClaim && !ownProfile && !ownEntitlement && !ownTour)) {
                response.setStatus(403); response.setContentType("application/json");
                response.getWriter().write("{\"message\":\"External charge has ended or is not effective. Only authorised own TA/DA access may continue.\"}");
                return false;
            }
        }
        return true;
    }
    @Configuration
    public static class Registration {
        @org.springframework.context.annotation.Bean
        public WebMvcConfigurer externalOfficerAccessConfigurer(EmployeeRepository employees,in.gov.jci.hrms.repository.TourRequestRepository tours) {
            var interceptor=new ExternalOfficerAccessInterceptor(employees); interceptor.setTours(tours);
            return new WebMvcConfigurer() {
                @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(interceptor).addPathPatterns("/api/**"); }
            };
        }
    }
}
