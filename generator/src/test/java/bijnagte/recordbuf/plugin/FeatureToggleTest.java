package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.PluginParameters.AvroMode;
import bijnagte.recordbuf.plugin.bridge.PluginParameters.ProtoMode;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.Protos;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import recordbuf.AvroControl;
import recordbuf.RecordbufOptions;

/**
 * Every {@link Feature} resolves its per-file enablement the same way: the file's explicit option,
 * then the plugin parameter, then the feature's default.
 */
class FeatureToggleTest {

  private static ProtoFile fileWith(Feature feature, boolean value) {
    return ProtoFile.builder().featureOptions(Map.of(feature, value)).build();
  }

  private static ProtoFile fileWithoutOptions() {
    return ProtoFile.builder().build();
  }

  /**
   * A file loaded from a descriptor whose {@code recordbuf.*} option for {@code feature} is set.
   */
  private static ProtoFile loadedWith(Feature feature, @Nullable Boolean value) {
    FileOptions.Builder options = FileOptions.newBuilder();
    if (value != null) {
      switch (feature) {
        case AVRO ->
            options.setExtension(
                RecordbufOptions.avro,
                value ? AvroControl.RECORDBUF_AVRO_ON : AvroControl.RECORDBUF_AVRO_OFF);
        case AVRO_LOGICAL_TYPES -> options.setExtension(RecordbufOptions.avroLogicalTypes, value);
        case JACKSON -> options.setExtension(RecordbufOptions.jackson, value);
        case GRAPHQL -> options.setExtension(RecordbufOptions.graphql, value);
        case JSON_SCHEMA -> options.setExtension(RecordbufOptions.jsonSchema, value);
        case GRPC -> options.setExtension(RecordbufOptions.grpc, value);
        case NATIVE_IMAGE, MICRONAUT_SERDE ->
            throw new IllegalArgumentException(feature.parameterKey() + " has no file option");
      }
    }
    FileDescriptorProto descriptor =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("f.proto")
            .setOptions(options)
            .build();
    return Protos.load(new FileTable(""), "pkg", descriptor);
  }

  @Test
  void parameterKeysAndDefaultsAreFixed() {
    assertEquals("avro", Feature.AVRO.parameterKey());
    assertEquals("avro_logical_types", Feature.AVRO_LOGICAL_TYPES.parameterKey());
    assertEquals("jackson", Feature.JACKSON.parameterKey());
    assertEquals("graphql", Feature.GRAPHQL.parameterKey());
    assertEquals("jsonschema", Feature.JSON_SCHEMA.parameterKey());
    assertEquals("grpc", Feature.GRPC.parameterKey());
    assertEquals("native_image", Feature.NATIVE_IMAGE.parameterKey());
    assertEquals("micronaut_serde", Feature.MICRONAUT_SERDE.parameterKey());
    EnumSet<Feature> onByDefault = EnumSet.noneOf(Feature.class);
    for (Feature feature : Feature.values()) {
      if (feature.defaultEnabled()) {
        onByDefault.add(feature);
      }
    }
    assertEquals(
        EnumSet.of(Feature.AVRO, Feature.AVRO_LOGICAL_TYPES, Feature.JACKSON, Feature.GRPC),
        onByDefault);
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void defaultAppliesWhenNothingIsSet(Feature feature) {
    assertEquals(
        feature.defaultEnabled(), BridgeContext.empty().enabled(feature, fileWithoutOptions()));
    // a parameter for another key leaves the default alone
    assertEquals(
        feature.defaultEnabled(),
        BridgeContext.parse("package_suffix=.rec").enabled(feature, fileWithoutOptions()));
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void flagOverridesTheDefault(Feature feature) {
    for (String on : new String[] {"on", "true", "1", "ON"}) {
      assertTrue(
          BridgeContext.parse(feature.parameterKey() + "=" + on)
              .enabled(feature, fileWithoutOptions()),
          on);
    }
    assertTrue(
        BridgeContext.parse(feature.parameterKey()).enabled(feature, fileWithoutOptions()),
        "bare flag");
    for (String off : new String[] {"off", "false", "0", "OFF"}) {
      assertFalse(
          BridgeContext.parse(feature.parameterKey() + "=" + off)
              .enabled(feature, fileWithoutOptions()),
          off);
    }
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void fileOptionBeatsTheFlag(Feature feature) {
    String key = feature.parameterKey();
    assertTrue(BridgeContext.parse(key + "=off").enabled(feature, fileWith(feature, true)));
    assertFalse(BridgeContext.parse(key + "=on").enabled(feature, fileWith(feature, false)));
    assertTrue(BridgeContext.empty().enabled(feature, fileWith(feature, true)));
    assertFalse(BridgeContext.empty().enabled(feature, fileWith(feature, false)));
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void aFileOptionOfAnotherFeatureDoesNotApply(Feature feature) {
    for (Feature other : Feature.values()) {
      if (other == feature) {
        continue;
      }
      assertEquals(
          feature.defaultEnabled(),
          BridgeContext.empty().enabled(feature, fileWith(other, !feature.defaultEnabled())));
    }
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void aMalformedFlagFailsEvenWhenTheFileOptionDecides(Feature feature) {
    String parameter = feature.parameterKey() + "=maybe";
    for (ProtoFile file : new ProtoFile[] {fileWithoutOptions(), fileWith(feature, true)}) {
      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> BridgeContext.parse(parameter).enabled(feature, file));
      String message = Objects.requireNonNull(e.getMessage());
      assertTrue(message.contains(feature.parameterKey()) && message.contains("maybe"), message);
    }
  }

  @ParameterizedTest
  @EnumSource(Feature.class)
  void aRunWithoutJacksonIgnoresAFileThatAsksForAFeatureThatNeedsIt(Feature feature) {
    ProtoFile asks = fileWith(feature, true);
    String key = feature.parameterKey();
    assertEquals(
        !feature.needsJackson(), BridgeContext.parse("jackson=off").enabled(feature, asks));
    // The run's own setting still counts, and so does a file that says no.
    assertTrue(BridgeContext.parse("jackson=off," + key + "=on").enabled(feature, asks));
    assertFalse(
        BridgeContext.parse("jackson=off," + key + "=on")
            .enabled(feature, fileWith(feature, false)));
    for (boolean jackson : new boolean[] {true, false}) {
      ProtoFile decides =
          ProtoFile.builder()
              .featureOptions(Map.of(Feature.JACKSON, jackson, Feature.JSON_SCHEMA, true))
              .build();
      assertTrue(BridgeContext.parse("jackson=off").enabled(Feature.JSON_SCHEMA, decides));
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = Feature.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = {"NATIVE_IMAGE", "MICRONAUT_SERDE"})
  void theLoaderReadsTheFileOption(Feature feature) {
    assertEquals(true, loadedWith(feature, true).featureOption(feature));
    assertEquals(false, loadedWith(feature, false).featureOption(feature));
    assertNull(loadedWith(feature, null).featureOption(feature));
    for (Feature other : Feature.values()) {
      if (other != feature) {
        assertNull(loadedWith(feature, true).featureOption(other));
      }
    }
  }

  @Test
  void bridgeContextModesDefaultToDirectAndParseFromParameters() {
    assertEquals(ProtoMode.DIRECT, BridgeContext.empty().protoMode());
    assertEquals(AvroMode.DIRECT, BridgeContext.empty().avroMode());
    assertEquals(ProtoMode.BOTH, BridgeContext.parse("proto_mode=both").protoMode());
    assertEquals(AvroMode.NATIVE, BridgeContext.parse("avro_mode=native").avroMode());
  }

  @Test
  void nativeImageHasNoFileOption() {
    assertNull(Feature.NATIVE_IMAGE.fileOption(FileOptions.getDefaultInstance()));
    assertFalse(BridgeContext.empty().enabled(Feature.NATIVE_IMAGE, fileWithoutOptions()));
    assertTrue(
        BridgeContext.parse("native_image=on").enabled(Feature.NATIVE_IMAGE, fileWithoutOptions()));
  }

  @Test
  void micronautSerdeHasNoFileOption() {
    assertNull(Feature.MICRONAUT_SERDE.fileOption(FileOptions.getDefaultInstance()));
    assertFalse(BridgeContext.empty().enabled(Feature.MICRONAUT_SERDE, fileWithoutOptions()));
    assertTrue(
        BridgeContext.parse("micronaut_serde=on")
            .enabled(Feature.MICRONAUT_SERDE, fileWithoutOptions()));
  }

  @Test
  void avroNoneMeansUnset() {
    FileOptions options =
        FileOptions.newBuilder()
            .setExtension(RecordbufOptions.avro, AvroControl.RECORDBUF_AVRO_NONE)
            .build();
    assertNull(Feature.AVRO.fileOption(options));
    assertNull(Feature.AVRO.fileOption(FileOptions.getDefaultInstance()));

    FileDescriptorProto descriptor =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("f.proto")
            .setOptions(options)
            .build();
    ProtoFile file = Protos.load(new FileTable(""), "pkg", descriptor);
    assertTrue(file.featureOptions().isEmpty());
    assertFalse(BridgeContext.parse("avro=off").enabled(Feature.AVRO, file));
    assertTrue(BridgeContext.empty().enabled(Feature.AVRO, file));
  }

  @Test
  void featureOptionsAreCopiedAndUnsetBecomesEmpty() {
    Map<Feature, Boolean> source = new EnumMap<>(Feature.class);
    source.put(Feature.GRPC, false);
    ProtoFile file = ProtoFile.builder().featureOptions(source).build();
    source.put(Feature.GRPC, true);
    assertEquals(false, file.featureOption(Feature.GRPC));
    assertTrue(ProtoFile.builder().build().featureOptions().isEmpty());
  }
}
