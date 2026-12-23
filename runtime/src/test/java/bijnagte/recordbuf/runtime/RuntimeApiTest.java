package bijnagte.recordbuf.runtime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The check generated code makes of the runtime it runs on. */
class RuntimeApiTest {

  @Test
  void codeOfThisOrAnEarlierLevelRuns() {
    assertDoesNotThrow(() -> RuntimeApi.require(RuntimeApi.LEVEL));
    assertDoesNotThrow(() -> RuntimeApi.require(RuntimeApi.LEVEL - 1));
  }

  @Test
  void codeThatNeedsANewerRuntimeSaysWhatToUpgrade() {
    LinkageError e =
        assertThrows(LinkageError.class, () -> RuntimeApi.require(RuntimeApi.LEVEL + 1));

    assertTrue(String.valueOf(e.getMessage()).contains("Upgrade recordbuf-runtime"));
  }
}
