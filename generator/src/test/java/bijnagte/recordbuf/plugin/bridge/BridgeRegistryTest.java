package bijnagte.recordbuf.plugin.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The registry merges the native-image needs of the bridges enabled for a file. */
class BridgeRegistryTest {

  /** A bridge that emits nothing and reports fixed native-image needs. */
  private record Needy(boolean enabled, NativeImageHints hints) implements FormatBridge {
    @Override
    public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
      return enabled;
    }

    @Override
    public List<CodeGeneratorResponse.File> emit(ProtoFile file, BridgeContext ctx) {
      return List.of();
    }

    @Override
    public NativeImageHints nativeImageHints(ProtoFile file, BridgeContext ctx) {
      return hints;
    }
  }

  /** A bridge that keeps the interface's default of needing nothing. */
  private record Plain() implements FormatBridge {
    @Override
    public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
      return true;
    }

    @Override
    public List<CodeGeneratorResponse.File> emit(ProtoFile file, BridgeContext ctx) {
      return List.of();
    }
  }

  @Test
  void theDefaultNeedsNothing() {
    NativeImageHints hints =
        new Plain().nativeImageHints(ProtoFile.builder().build(), BridgeContext.empty());

    assertTrue(hints.isEmpty());
  }

  @Test
  void hintsOfEnabledBridgesAreMergedSortedAndDistinct() {
    BridgeRegistry registry =
        new BridgeRegistry(
            List.of(
                new Needy(true, NativeImageHints.of(Set.of("b.B", "a.A"), Set.of("b.B"))),
                new Plain(),
                new Needy(false, NativeImageHints.of(Set.of("skipped.S"), Set.of("skipped.S"))),
                new Needy(true, NativeImageHints.of(Set.of("a.A", "c.C"), Set.of("a.A", "b.B")))));

    NativeImageHints hints =
        registry.nativeImageHints(ProtoFile.builder().build(), BridgeContext.empty());

    assertEquals(List.of("a.A", "b.B", "c.C"), List.copyOf(hints.constructorReflectionTypes()));
    assertEquals(List.of("a.A", "b.B"), List.copyOf(hints.runTimeInitClasses()));
  }

  @Test
  void noBridgesMeansNoNeeds() {
    NativeImageHints hints =
        new BridgeRegistry(List.of())
            .nativeImageHints(ProtoFile.builder().build(), BridgeContext.empty());

    assertEquals(NativeImageHints.NONE, hints);
    assertTrue(hints.isEmpty());
  }
}
