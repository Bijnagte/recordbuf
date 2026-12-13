package bijnagte.recordbuf.fixture.viewcross;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.viewcross.rec.Parcel;
import bijnagte.recordbuf.fixture.viewremote.rec.Origin;
import java.util.List;

/**
 * The golden cases of family {@code viewcross}: a composite that flattens a view declared in
 * another proto package. {@link Parcel} is declared in {@code view_cross.proto}, its {@link Origin}
 * view in {@code view_remote.proto}, so the Avro schema of a parcel crosses a package boundary.
 * Every message carries {@code (recordbuf.protobuf_java)}, so each case has all five goldens.
 * Protobuf binary, proto3 JSON and Avro keep the view nested; the Jackson golden is flat, the
 * view's leaves properties of the composite.
 *
 * <ul>
 *   <li>{@code parcel-full}: a parcel with its {@code label} and its nullable {@code origin} view;
 *   <li>{@code parcel-origin-absent}: the nullable view absent;
 *   <li>{@code parcel-origin-empty}: the view present but empty. Protobuf binary, proto3 JSON and
 *       Avro keep it present. Its leaves have presence, so Jackson writes none of them, and a view
 *       with no flat property reads back as absent: the Jackson golden deserializes to the parcel
 *       without it;
 *   <li>{@code origin}: the cross-package view record alone.
 * </ul>
 */
public final class ViewCrossCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "viewcross";

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "parcel-full", parcelFull())),
        build(jacksonLossless(FAMILY, "parcel-origin-absent", parcelOriginAbsent())),
        build(
            jacksonExpectedAfterTrip(
                FAMILY, "parcel-origin-empty", parcelOriginEmpty(), parcelOriginAbsent())),
        build(jacksonLossless(FAMILY, "origin", origin())));
  }

  /** The view of {@code parcel-full}, declared in another package than the composite. */
  public static Origin origin() {
    return Origin.builder().city("Ghent").country("BE").build();
  }

  /** A parcel with its direct field and its view set. */
  public static Parcel parcelFull() {
    return Parcel.builder().label("fragile").origin(origin()).build();
  }

  /** {@link #parcelFull()} with the nullable view absent. */
  public static Parcel parcelOriginAbsent() {
    return parcelFull().toBuilder().origin(null).build();
  }

  /** {@link #parcelFull()} with the view present but empty. */
  public static Parcel parcelOriginEmpty() {
    return parcelFull().toBuilder().origin(Origin.builder().build()).build();
  }
}
