package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class LocalStorageServiceLifecycleTest {
 @TempDir Path root;
 private LocalStorageServiceImpl storage(){
  DocumentVaultCrypto crypto=new DocumentVaultCrypto("", "", new MockEnvironment()); crypto.validate();
  return new LocalStorageServiceImpl(root.toString(),crypto);
 }
 @Test void purgeDeletesOnlyTheServerOwnedObjectAndIsIdempotent() throws Exception {
  LocalStorageServiceImpl s=storage(); String key="personal-file/9/safe.bin"; s.store(key,"synthetic".getBytes());
  UUID operation=UUID.randomUUID();
  assertThat(s.purge(new DocumentStorageService.PurgeRequest(key,operation)).outcome()).isEqualTo(DocumentStorageService.PurgeOutcome.PURGED);
  assertThat(s.purge(new DocumentStorageService.PurgeRequest(key,operation)).outcome()).isEqualTo(DocumentStorageService.PurgeOutcome.ALREADY_ABSENT);
  assertThat(Files.exists(root.resolve(key))).isFalse();
 }
 @Test void purgeRejectsRootEscape() {
  assertThatIllegalArgumentException().isThrownBy(()->storage().purge(new DocumentStorageService.PurgeRequest("../../outside",UUID.randomUUID())));
 }
}
