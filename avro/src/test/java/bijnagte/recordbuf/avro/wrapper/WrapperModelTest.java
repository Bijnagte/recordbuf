package bijnagte.recordbuf.avro.wrapper;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.avro.specific.SpecificData;
import org.junit.jupiter.api.Test;

/** The model of a generated wrapper turns custom coders on and finds classes through its loader. */
class WrapperModelTest {

  @Test
  void customCodersAreOnAndTheModelIsASubclass() {
    SpecificData model = new WrapperModel(getClass().getClassLoader());
    assertTrue(model.useCustomCoders());
    assertTrue(model.getClass() != SpecificData.class);
  }

  @Test
  void theModelResolvesClassesThroughTheLoaderItWasGiven() throws ClassNotFoundException {
    ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
    WrapperModel model = new WrapperModel(loader);
    assertSame(String.class, Class.forName("java.lang.String", false, model.getClassLoader()));
    assertSame(loader, model.getClassLoader());
  }
}
