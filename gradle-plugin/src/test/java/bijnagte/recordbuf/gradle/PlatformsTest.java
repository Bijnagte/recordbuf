package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlatformsTest {

  @ParameterizedTest
  @CsvSource({
    "Linux, amd64, linux-x86_64",
    "Linux, x86_64, linux-x86_64",
    "Linux, aarch64, linux-aarch_64",
    "Mac OS X, x86_64, osx-x86_64",
    "Mac OS X, aarch64, osx-aarch_64",
    "Darwin, arm64, osx-aarch_64",
    "Windows 11, amd64, windows-x86_64",
  })
  void protocClassifierNamesTheFiveSupportedPlatforms(String os, String arch, String classifier) {
    assertEquals(classifier, Platforms.protocClassifier(os, arch));
  }

  @ParameterizedTest
  @CsvSource({"Windows 11, aarch64", "Linux, x86", "FreeBSD, amd64", "Linux, ppc64le"})
  void anUnsupportedPlatformNamesTheRecordbufProtocOverride(String os, String arch) {
    GradleException e =
        assertThrows(GradleException.class, () -> Platforms.protocClassifier(os, arch));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("recordbufProtoc"), message);
    assertTrue(message.contains("os.name=" + os), message);
  }

  @Test
  void detectionIgnoresCase() {
    assertEquals("linux-x86_64", Platforms.protocClassifier("LINUX", "AMD64"));
  }
}
