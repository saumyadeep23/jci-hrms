package in.gov.jci.hrms.service;
import java.io.IOException;import java.nio.file.*;import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;import org.springframework.stereotype.Service;
@Service public class TemporarySensitiveFileStore {
 private final Path root;
 public TemporarySensitiveFileStore(@Value("${hrms.security-admission.temp-dir:${java.io.tmpdir}/jci-epf-processing}") String dir){root=Path.of(dir).toAbsolutePath().normalize();}
 public Path write(byte[] content) throws IOException {Files.createDirectories(root);Path file=root.resolve(UUID.randomUUID()+".bin");return Files.write(file,content,StandardOpenOption.CREATE_NEW);}
 public void delete(Path file) throws IOException {if(file!=null)Files.deleteIfExists(file);}
}
