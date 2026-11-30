package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProtocLocatorTest {

  private static final Path OVERRIDE = Path.of("/custom/protoc");
  private static final Path BUNDLED = Path.of("/cache/protoc");
  private static final Path ON_PATH = Path.of("/usr/bin/protoc");

  private static ProtocLocator locator(
      Set<Path> runnable, Optional<Path> bundled, Optional<Path> onPath) {
    return new ProtocLocator(runnable::contains, List.of(() -> bundled), () -> onPath);
  }

  @Test
  void overrideWinsOverBundled() {
    var l = locator(Set.of(OVERRIDE, BUNDLED, ON_PATH), Optional.of(BUNDLED), Optional.of(ON_PATH));
    assertEquals(OVERRIDE, l.locate(Optional.of(OVERRIDE)));
  }

  @Test
  void bundledWinsOverPath() {
    var l = locator(Set.of(BUNDLED, ON_PATH), Optional.of(BUNDLED), Optional.of(ON_PATH));
    assertEquals(BUNDLED, l.locate(Optional.empty()));
  }

  @Test
  void fallsThroughToPathWhenNothingIsBundled() {
    var l = locator(Set.of(ON_PATH), Optional.empty(), Optional.of(ON_PATH));
    assertEquals(ON_PATH, l.locate(Optional.empty()));
  }

  @Test
  void fallsThroughWhenTheBundledBinaryDoesNotRun() {
    var l = locator(Set.of(ON_PATH), Optional.of(BUNDLED), Optional.of(ON_PATH));
    assertEquals(ON_PATH, l.locate(Optional.empty()));
  }

  @Test
  void aBrokenOverrideIsAnErrorNotASilentFallback() {
    var l = locator(Set.of(BUNDLED), Optional.of(BUNDLED), Optional.empty());
    var e = assertThrows(ProtocNotFoundException.class, () -> l.locate(Optional.of(OVERRIDE)));
    assertTrue(e.getMessage().contains("--protoc"), e.getMessage());
    assertTrue(e.getMessage().contains(OVERRIDE.toString()), e.getMessage());
  }

  @Test
  void nothingResolvableListsEveryPlaceTried() {
    var l = locator(Set.of(), Optional.of(BUNDLED), Optional.of(ON_PATH));
    var e = assertThrows(ProtocNotFoundException.class, () -> l.locate(Optional.empty()));
    assertTrue(e.getMessage().contains(BUNDLED.toString()), e.getMessage());
    assertTrue(e.getMessage().contains(ON_PATH.toString()), e.getMessage());
    assertTrue(e.getMessage().contains("--protoc"), e.getMessage());
  }

  @Test
  void aSecondBundledRootIsTriedWhenTheFirstFails() {
    Path second = Path.of("/tmp/protoc");
    var l =
        new ProtocLocator(
            Set.of(second)::contains,
            List.of(() -> Optional.of(BUNDLED), () -> Optional.of(second)),
            Optional::empty);
    assertEquals(second, l.locate(Optional.empty()));
  }
}
