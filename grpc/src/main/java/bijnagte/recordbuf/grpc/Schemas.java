package bijnagte.recordbuf.grpc;

import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import io.grpc.protobuf.ProtoMethodDescriptorSupplier;
import io.grpc.protobuf.ProtoServiceDescriptorSupplier;
import java.util.Objects;

/**
 * The schema descriptors {@link RecordbufGrpc} puts on generated method and service descriptors.
 * They implement grpc-protobuf's supplier interfaces, which is how {@code ProtoReflectionService}
 * finds the {@code .proto} file of every service a server binds.
 */
final class Schemas {

  private Schemas() {}

  /** A service's schema: its embedded file and its name within that file. */
  static class ServiceSchema implements ProtoServiceDescriptorSupplier {

    private final FileDescriptors.Source file;
    private final String serviceName;

    ServiceSchema(FileDescriptors.Source file, String serviceName) {
      this.file = Objects.requireNonNull(file, "file");
      this.serviceName = Objects.requireNonNull(serviceName, "serviceName");
    }

    @Override
    public FileDescriptor getFileDescriptor() {
      return file.get();
    }

    @Override
    public ServiceDescriptor getServiceDescriptor() {
      ServiceDescriptor service = getFileDescriptor().findServiceByName(serviceName);
      if (service == null) {
        throw new IllegalStateException(
            "service " + serviceName + " is not declared in " + file.fileName());
      }
      return service;
    }
  }

  /** A method's schema: its service's schema plus the rpc name. */
  static final class MethodSchema extends ServiceSchema implements ProtoMethodDescriptorSupplier {

    private final String methodName;

    MethodSchema(FileDescriptors.Source file, String serviceName, String methodName) {
      super(file, serviceName);
      this.methodName = Objects.requireNonNull(methodName, "methodName");
    }

    @Override
    public MethodDescriptor getMethodDescriptor() {
      MethodDescriptor method = getServiceDescriptor().findMethodByName(methodName);
      if (method == null) {
        throw new IllegalStateException(
            "rpc " + methodName + " is not declared in " + getServiceDescriptor().getFullName());
      }
      return method;
    }
  }
}
