package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtocCacheTest {

  private static final Platform LINUX = new Platform("linux", "x86_64");

  /** A fake classpath: resource path to content. */
  private static ProtocCache.Resources resources(Map<String, String> content) {
    return path -> {
      String v = content.get(path);
      return v == null ? null : new ByteArrayInputStream(v.getBytes(StandardCharsets.UTF_8));
    };
  }

  private static Map<String, String> bundle() {
    Map<String, String> m = new HashMap<>();
    m.put("protoc/VERSION", "9.9.9\n");
    m.put("protoc/linux-x86_64/protoc", "#!/bin/sh\necho libprotoc 9.9.9\n");
    m.put("google/protobuf/any.proto", "syntax = \"proto3\";");
    m.put("recordbuf_options.proto", "syntax = \"proto2\";");
    return m;
  }

  @Test
  void platformDetectionMapsJvmNamesToProtocClassifiers(@TempDir Path tmp) {
    assertEquals(
        Optional.of(new Platform("osx", "aarch_64")), Platform.detect("Mac OS X", "aarch64"));
    assertEquals(Optional.of(new Platform("linux", "x86_64")), Platform.detect("Linux", "amd64"));
    assertEquals(
        Optional.of(new Platform("windows", "x86_64")), Platform.detect("Windows 11", "amd64"));
    assertEquals(Optional.empty(), Platform.detect("Linux", "s390x"));
    assertEquals(Optional.empty(), Platform.detect("FreeBSD", "amd64"));
    assertEquals("protoc.exe", new Platform("windows", "x86_64").exeName());
    assertEquals("osx-aarch_64", new Platform("osx", "aarch_64").dir());
  }

  @Test
  void extractsOnFirstUseAndReusesTheSameFile(@TempDir Path tmp) throws IOException {
    ProtocCache cache = new ProtocCache(tmp, resources(bundle()), LINUX);
    Path first = cache.bundledProtoc().orElseThrow();
    long modified = Files.getLastModifiedTime(first).toMillis();
    Path second = cache.bundledProtoc().orElseThrow();
    assertEquals(first, second);
    assertEquals(modified, Files.getLastModifiedTime(second).toMillis());
    assertTrue(Files.isExecutable(first));
    assertTrue(first.toString().contains("9.9.9-linux-x86_64"), first.toString());
  }

  @Test
  void noBundledBinaryMeansEmpty(@TempDir Path tmp) throws IOException {
    Map<String, String> none = new HashMap<>(bundle());
    none.remove("protoc/linux-x86_64/protoc");
    assertEquals(Optional.empty(), new ProtocCache(tmp, resources(none), LINUX).bundledProtoc());
    none.remove("protoc/VERSION");
    assertEquals(Optional.empty(), new ProtocCache(tmp, resources(none), LINUX).bundledProtoc());
  }

  @Test
  void includeDirHoldsWktAndOptionsAndIsContentAddressed(@TempDir Path tmp) throws IOException {
    Path dir = new ProtocCache(tmp, resources(bundle()), LINUX).includeDir();
    assertTrue(Files.exists(dir.resolve("google/protobuf/any.proto")));
    assertTrue(Files.exists(dir.resolve("recordbuf_options.proto")));

    Map<String, String> changed = new HashMap<>(bundle());
    changed.put("recordbuf_options.proto", "syntax = \"proto2\"; // newer");
    Path other = new ProtocCache(tmp, resources(changed), LINUX).includeDir();
    assertNotEquals(dir, other, "a changed options proto must not reuse a stale include dir");
    assertEquals(dir, new ProtocCache(tmp, resources(bundle()), LINUX).includeDir());
  }

  @Test
  void concurrentExtractionsLeaveOneValidExecutable(@TempDir Path tmp) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      var futures = new ArrayList<CompletableFuture<Path>>();
      for (int i = 0; i < 8; i++) {
        futures.add(
            CompletableFuture.supplyAsync(
                () -> {
                  try {
                    return new ProtocCache(tmp, resources(bundle()), LINUX)
                        .bundledProtoc()
                        .orElseThrow();
                  } catch (IOException e) {
                    throw new IllegalStateException(e);
                  }
                },
                pool));
      }
      Path expected = futures.get(0).get();
      for (var f : futures) {
        assertEquals(expected, f.get());
      }
      assertEquals("#!/bin/sh\necho libprotoc 9.9.9\n", Files.readString(expected));
      try (var leftovers = Files.list(expected.getParent())) {
        assertEquals(1, leftovers.count(), "no temp files left behind");
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void unwritableRootFailsWithIoException(@TempDir Path tmp) throws IOException {
    Path file = Files.createFile(tmp.resolve("not-a-dir"));
    ProtocCache cache = new ProtocCache(file.resolve("sub"), resources(bundle()), LINUX);
    try {
      cache.bundledProtoc();
      assertFalse(true, "expected an IOException");
    } catch (IOException expected) {
      // the locator falls back to the next root
    }
  }

  @Test
  void cacheRootFollowsThePlatformConventions() {
    assertEquals(
        Path.of("/home/u/Library/Caches/recordbuf"),
        ProtocCache.userCacheRoot("Mac OS X", Map.of(), "/home/u"));
    assertEquals(
        Path.of("/xdg/recordbuf"),
        ProtocCache.userCacheRoot("Linux", Map.of("XDG_CACHE_HOME", "/xdg"), "/home/u"));
    assertEquals(
        Path.of("/home/u/.cache/recordbuf"),
        ProtocCache.userCacheRoot("Linux", Map.of(), "/home/u"));
    assertEquals(
        Path.of("C:\\Users\\u\\AppData\\Local", "recordbuf", "cache"),
        ProtocCache.userCacheRoot(
            "Windows 11", Map.of("LOCALAPPDATA", "C:\\Users\\u\\AppData\\Local"), "C:\\Users\\u"));
  }
}
