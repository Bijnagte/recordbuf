package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Properties;
import org.apache.maven.plugin.MojoExecutionException;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

class AbstractGenerateMojoTest {

  private static Xpp3Dom configuration(String... children) {
    Xpp3Dom configuration = new Xpp3Dom("configuration");
    for (String child : children) {
      Xpp3Dom element = new Xpp3Dom(child);
      element.setValue("true");
      configuration.addChild(element);
    }
    return configuration;
  }

  @Test
  void noConfigurationOrNoRetiredParameterPasses() throws MojoExecutionException {
    assertDoesNotThrow(() -> AbstractGenerateMojo.checkRetiredConfiguration(null));
    assertDoesNotThrow(
        () -> AbstractGenerateMojo.checkRetiredConfiguration(new Xpp3Dom("configuration")));
    assertDoesNotThrow(() ->
        AbstractGenerateMojo.checkRetiredConfiguration(configuration("protoMode", "avroMode")));
  }

  @Test
  void avroNativeNamesAvroMode() {
    MojoExecutionException e =
        assertThrows(
            MojoExecutionException.class,
            () -> AbstractGenerateMojo.checkRetiredConfiguration(configuration("avroNative")));
    assertTrue(String.valueOf(e.getMessage()).contains("avroNative"), e.getMessage());
    assertTrue(String.valueOf(e.getMessage()).contains("avroMode"), e.getMessage());
  }

  @Test
  void protobufJavaNamesProtoMode() {
    MojoExecutionException e =
        assertThrows(
            MojoExecutionException.class,
            () -> AbstractGenerateMojo.checkRetiredConfiguration(configuration("protobufJava")));
    assertTrue(String.valueOf(e.getMessage()).contains("protobufJava"), e.getMessage());
    assertTrue(String.valueOf(e.getMessage()).contains("protoMode"), e.getMessage());
  }

  @Test
  void retiredUserPropertiesNameTheirReplacements() {
    Properties avroNative = new Properties();
    avroNative.setProperty("recordbuf.avroNative", "true");
    MojoExecutionException avroError =
        assertThrows(
            MojoExecutionException.class,
            () -> AbstractGenerateMojo.checkRetiredUserProperties(avroNative));
    assertTrue(
        String.valueOf(avroError.getMessage()).contains("avroNative"), avroError.getMessage());
    assertTrue(String.valueOf(avroError.getMessage()).contains("avroMode"), avroError.getMessage());

    Properties protobufJava = new Properties();
    protobufJava.setProperty("recordbuf.protobufJava", "true");
    MojoExecutionException protoError =
        assertThrows(
            MojoExecutionException.class,
            () -> AbstractGenerateMojo.checkRetiredUserProperties(protobufJava));
    assertTrue(
        String.valueOf(protoError.getMessage()).contains("protobufJava"), protoError.getMessage());
    assertTrue(
        String.valueOf(protoError.getMessage()).contains("protoMode"), protoError.getMessage());

    assertDoesNotThrow(() -> AbstractGenerateMojo.checkRetiredUserProperties(new Properties()));
  }
}
