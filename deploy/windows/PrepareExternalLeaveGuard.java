import in.gov.jci.hrms.dto.LeaveApplicationRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.pool.TypePool;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.Optional;
import java.util.jar.JarFile;
import static net.bytebuddy.matcher.ElementMatchers.*;

/** Build-time only: retain the deployed leave service and inline just the external-personnel guard. */
class PrepareExternalLeaveGuard {
    public static class Guard {
        @Advice.OnMethodEnter
        public static void check(@Advice.Argument(0) LeaveApplicationRequest request,
                @Advice.Argument(1) Long callerEmployeeId,@Advice.Argument(2) boolean onBehalfPermitted,
                @Advice.FieldValue("employeeRepository") EmployeeRepository employees) {
            if(!onBehalfPermitted && !request.employeeId().equals(callerEmployeeId)) return;
            Employee employee=employees.findById(request.employeeId()).orElse(null);
            if(employee!=null && employee.isExternalOfficer())
                throw new BusinessRuleViolationException("JCI leave is not applicable to external officers on additional charge");
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("Expected baseline JAR and output class path");
        smokeTest();
        String name="in.gov.jci.hrms.service.LeaveApplicationService";
        byte[] baseline;
        try(JarFile jar=new JarFile(args[0])) {
            baseline=jar.getInputStream(jar.getJarEntry("BOOT-INF/classes/"+name.replace('.','/')+".class")).readAllBytes();
        }
        try(ClassFileLocator locator=new ClassFileLocator.Compound(ClassFileLocator.Simple.of(name,baseline),
                ClassFileLocator.ForClassLoader.of(PrepareExternalLeaveGuard.class.getClassLoader()))) {
            TypeDescription type=TypePool.Default.of(locator).describe(name).resolve();
            long targets=type.getDeclaredMethods().filter(named("create").and(takesArguments(3))).size();
            if(targets!=1) throw new IllegalStateException("Expected one deployed create(request, caller, onBehalf) method");
            byte[] patched=new ByteBuddy().redefine(type,locator)
                .visit(Advice.to(Guard.class).on(named("create").and(takesArguments(3)))).make().getBytes();
            Path output=Path.of(args[1]);Files.createDirectories(output.getParent());Files.write(output,patched);
        }
        System.out.println("Prepared and smoke-tested external leave guard; deployed notification code preserved.");
    }
    private static void smokeTest() {
        LocalDate date=LocalDate.of(2026,12,18);
        Employee internal=new Employee("2800","Internal","Officer","internal@jcimail.in",date,new Department("IT","IT"),new Designation("Manager"));
        Employee external=new Employee("EXT-0001","External","Officer","external@parent.gov.in",date,new Department("VIG","Vigilance"),new Designation("CVO"));
        external.configureExternalOfficer("Parent","Director","TEST","test.pdf",date,null,"E9",null,"TEST");
        Employee[] selected={internal};
        EmployeeRepository repository=(EmployeeRepository)Proxy.newProxyInstance(EmployeeRepository.class.getClassLoader(),new Class<?>[]{EmployeeRepository.class},
            (proxy,method,values)->{if(method.getName().equals("findById"))return Optional.of(selected[0]);throw new UnsupportedOperationException(method.getName());});
        LeaveApplicationRequest request=new LeaveApplicationRequest(1L,1L,date,date,BigDecimal.ONE,"test",LeaveSession.FULL_DAY);
        Guard.check(request,1L,false,repository);
        selected[0]=external;
        boolean rejected=false;
        try{Guard.check(request,1L,false,repository);}catch(BusinessRuleViolationException expected){rejected=true;}
        if(!rejected)throw new IllegalStateException("External leave guard did not reject the request");
        Guard.check(request,2L,false,repository); // Existing ownership checks retain precedence.
    }
}
