package rl_env;

import static io.grpc.MethodDescriptor.generateFullMethodName;

/**
 * <pre>
 * 定义强化学习环境服务
 * </pre>
 */
@javax.annotation.Generated(
    value = "by gRPC proto compiler (version 1.63.0)",
    comments = "Source: env.proto")
@io.grpc.stub.annotations.GrpcGenerated
public final class RLEnvironmentServiceGrpc {

  private RLEnvironmentServiceGrpc() {}

  public static final java.lang.String SERVICE_NAME = "rl_env.RLEnvironmentService";

  // Static method descriptors that strictly reflect the proto.
  private static volatile io.grpc.MethodDescriptor<rl_env.Env.Empty,
      rl_env.Env.State> getResetMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Reset",
      requestType = rl_env.Env.Empty.class,
      responseType = rl_env.Env.State.class,
      methodType = io.grpc.MethodDescriptor.MethodType.UNARY)
  public static io.grpc.MethodDescriptor<rl_env.Env.Empty,
      rl_env.Env.State> getResetMethod() {
    io.grpc.MethodDescriptor<rl_env.Env.Empty, rl_env.Env.State> getResetMethod;
    if ((getResetMethod = RLEnvironmentServiceGrpc.getResetMethod) == null) {
      synchronized (RLEnvironmentServiceGrpc.class) {
        if ((getResetMethod = RLEnvironmentServiceGrpc.getResetMethod) == null) {
          RLEnvironmentServiceGrpc.getResetMethod = getResetMethod =
              io.grpc.MethodDescriptor.<rl_env.Env.Empty, rl_env.Env.State>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.UNARY)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Reset"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  rl_env.Env.Empty.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  rl_env.Env.State.getDefaultInstance()))
              .setSchemaDescriptor(new RLEnvironmentServiceMethodDescriptorSupplier("Reset"))
              .build();
        }
      }
    }
    return getResetMethod;
  }

  private static volatile io.grpc.MethodDescriptor<rl_env.Env.Action,
      rl_env.Env.StepResult> getStepMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Step",
      requestType = rl_env.Env.Action.class,
      responseType = rl_env.Env.StepResult.class,
      methodType = io.grpc.MethodDescriptor.MethodType.UNARY)
  public static io.grpc.MethodDescriptor<rl_env.Env.Action,
      rl_env.Env.StepResult> getStepMethod() {
    io.grpc.MethodDescriptor<rl_env.Env.Action, rl_env.Env.StepResult> getStepMethod;
    if ((getStepMethod = RLEnvironmentServiceGrpc.getStepMethod) == null) {
      synchronized (RLEnvironmentServiceGrpc.class) {
        if ((getStepMethod = RLEnvironmentServiceGrpc.getStepMethod) == null) {
          RLEnvironmentServiceGrpc.getStepMethod = getStepMethod =
              io.grpc.MethodDescriptor.<rl_env.Env.Action, rl_env.Env.StepResult>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.UNARY)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Step"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  rl_env.Env.Action.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  rl_env.Env.StepResult.getDefaultInstance()))
              .setSchemaDescriptor(new RLEnvironmentServiceMethodDescriptorSupplier("Step"))
              .build();
        }
      }
    }
    return getStepMethod;
  }

  /**
   * Creates a new async stub that supports all call types for the service
   */
  public static RLEnvironmentServiceStub newStub(io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceStub>() {
        @java.lang.Override
        public RLEnvironmentServiceStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new RLEnvironmentServiceStub(channel, callOptions);
        }
      };
    return RLEnvironmentServiceStub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports unary and streaming output calls on the service
   */
  public static RLEnvironmentServiceBlockingStub newBlockingStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceBlockingStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceBlockingStub>() {
        @java.lang.Override
        public RLEnvironmentServiceBlockingStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new RLEnvironmentServiceBlockingStub(channel, callOptions);
        }
      };
    return RLEnvironmentServiceBlockingStub.newStub(factory, channel);
  }

  /**
   * Creates a new ListenableFuture-style stub that supports unary calls on the service
   */
  public static RLEnvironmentServiceFutureStub newFutureStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceFutureStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<RLEnvironmentServiceFutureStub>() {
        @java.lang.Override
        public RLEnvironmentServiceFutureStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new RLEnvironmentServiceFutureStub(channel, callOptions);
        }
      };
    return RLEnvironmentServiceFutureStub.newStub(factory, channel);
  }

  /**
   * <pre>
   * 定义强化学习环境服务
   * </pre>
   */
  public interface AsyncService {

    /**
     * <pre>
     * 定义 reset 方法：
     * 接收一个空的请求 (Empty)，返回环境的初始状态 (State)。
     * </pre>
     */
    default void reset(rl_env.Env.Empty request,
        io.grpc.stub.StreamObserver<rl_env.Env.State> responseObserver) {
      io.grpc.stub.ServerCalls.asyncUnimplementedUnaryCall(getResetMethod(), responseObserver);
    }

    /**
     * <pre>
     * 定义 step 方法：
     * 接收智能体选择的动作 (Action)，返回下一步的结果 (StepResult)。
     * </pre>
     */
    default void step(rl_env.Env.Action request,
        io.grpc.stub.StreamObserver<rl_env.Env.StepResult> responseObserver) {
      io.grpc.stub.ServerCalls.asyncUnimplementedUnaryCall(getStepMethod(), responseObserver);
    }
  }

  /**
   * Base class for the server implementation of the service RLEnvironmentService.
   * <pre>
   * 定义强化学习环境服务
   * </pre>
   */
  public static abstract class RLEnvironmentServiceImplBase
      implements io.grpc.BindableService, AsyncService {

    @java.lang.Override public final io.grpc.ServerServiceDefinition bindService() {
      return RLEnvironmentServiceGrpc.bindService(this);
    }
  }

  /**
   * A stub to allow clients to do asynchronous rpc calls to service RLEnvironmentService.
   * <pre>
   * 定义强化学习环境服务
   * </pre>
   */
  public static final class RLEnvironmentServiceStub
      extends io.grpc.stub.AbstractAsyncStub<RLEnvironmentServiceStub> {
    private RLEnvironmentServiceStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected RLEnvironmentServiceStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new RLEnvironmentServiceStub(channel, callOptions);
    }

    /**
     * <pre>
     * 定义 reset 方法：
     * 接收一个空的请求 (Empty)，返回环境的初始状态 (State)。
     * </pre>
     */
    public void reset(rl_env.Env.Empty request,
        io.grpc.stub.StreamObserver<rl_env.Env.State> responseObserver) {
      io.grpc.stub.ClientCalls.asyncUnaryCall(
          getChannel().newCall(getResetMethod(), getCallOptions()), request, responseObserver);
    }

    /**
     * <pre>
     * 定义 step 方法：
     * 接收智能体选择的动作 (Action)，返回下一步的结果 (StepResult)。
     * </pre>
     */
    public void step(rl_env.Env.Action request,
        io.grpc.stub.StreamObserver<rl_env.Env.StepResult> responseObserver) {
      io.grpc.stub.ClientCalls.asyncUnaryCall(
          getChannel().newCall(getStepMethod(), getCallOptions()), request, responseObserver);
    }
  }

  /**
   * A stub to allow clients to do synchronous rpc calls to service RLEnvironmentService.
   * <pre>
   * 定义强化学习环境服务
   * </pre>
   */
  public static final class RLEnvironmentServiceBlockingStub
      extends io.grpc.stub.AbstractBlockingStub<RLEnvironmentServiceBlockingStub> {
    private RLEnvironmentServiceBlockingStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected RLEnvironmentServiceBlockingStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new RLEnvironmentServiceBlockingStub(channel, callOptions);
    }

    /**
     * <pre>
     * 定义 reset 方法：
     * 接收一个空的请求 (Empty)，返回环境的初始状态 (State)。
     * </pre>
     */
    public rl_env.Env.State reset(rl_env.Env.Empty request) {
      return io.grpc.stub.ClientCalls.blockingUnaryCall(
          getChannel(), getResetMethod(), getCallOptions(), request);
    }

    /**
     * <pre>
     * 定义 step 方法：
     * 接收智能体选择的动作 (Action)，返回下一步的结果 (StepResult)。
     * </pre>
     */
    public rl_env.Env.StepResult step(rl_env.Env.Action request) {
      return io.grpc.stub.ClientCalls.blockingUnaryCall(
          getChannel(), getStepMethod(), getCallOptions(), request);
    }
  }

  /**
   * A stub to allow clients to do ListenableFuture-style rpc calls to service RLEnvironmentService.
   * <pre>
   * 定义强化学习环境服务
   * </pre>
   */
  public static final class RLEnvironmentServiceFutureStub
      extends io.grpc.stub.AbstractFutureStub<RLEnvironmentServiceFutureStub> {
    private RLEnvironmentServiceFutureStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected RLEnvironmentServiceFutureStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new RLEnvironmentServiceFutureStub(channel, callOptions);
    }

    /**
     * <pre>
     * 定义 reset 方法：
     * 接收一个空的请求 (Empty)，返回环境的初始状态 (State)。
     * </pre>
     */
    public com.google.common.util.concurrent.ListenableFuture<rl_env.Env.State> reset(
        rl_env.Env.Empty request) {
      return io.grpc.stub.ClientCalls.futureUnaryCall(
          getChannel().newCall(getResetMethod(), getCallOptions()), request);
    }

    /**
     * <pre>
     * 定义 step 方法：
     * 接收智能体选择的动作 (Action)，返回下一步的结果 (StepResult)。
     * </pre>
     */
    public com.google.common.util.concurrent.ListenableFuture<rl_env.Env.StepResult> step(
        rl_env.Env.Action request) {
      return io.grpc.stub.ClientCalls.futureUnaryCall(
          getChannel().newCall(getStepMethod(), getCallOptions()), request);
    }
  }

  private static final int METHODID_RESET = 0;
  private static final int METHODID_STEP = 1;

  private static final class MethodHandlers<Req, Resp> implements
      io.grpc.stub.ServerCalls.UnaryMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ServerStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ClientStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.BidiStreamingMethod<Req, Resp> {
    private final AsyncService serviceImpl;
    private final int methodId;

    MethodHandlers(AsyncService serviceImpl, int methodId) {
      this.serviceImpl = serviceImpl;
      this.methodId = methodId;
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public void invoke(Req request, io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        case METHODID_RESET:
          serviceImpl.reset((rl_env.Env.Empty) request,
              (io.grpc.stub.StreamObserver<rl_env.Env.State>) responseObserver);
          break;
        case METHODID_STEP:
          serviceImpl.step((rl_env.Env.Action) request,
              (io.grpc.stub.StreamObserver<rl_env.Env.StepResult>) responseObserver);
          break;
        default:
          throw new AssertionError();
      }
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public io.grpc.stub.StreamObserver<Req> invoke(
        io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        default:
          throw new AssertionError();
      }
    }
  }

  public static final io.grpc.ServerServiceDefinition bindService(AsyncService service) {
    return io.grpc.ServerServiceDefinition.builder(getServiceDescriptor())
        .addMethod(
          getResetMethod(),
          io.grpc.stub.ServerCalls.asyncUnaryCall(
            new MethodHandlers<
              rl_env.Env.Empty,
              rl_env.Env.State>(
                service, METHODID_RESET)))
        .addMethod(
          getStepMethod(),
          io.grpc.stub.ServerCalls.asyncUnaryCall(
            new MethodHandlers<
              rl_env.Env.Action,
              rl_env.Env.StepResult>(
                service, METHODID_STEP)))
        .build();
  }

  private static abstract class RLEnvironmentServiceBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoFileDescriptorSupplier, io.grpc.protobuf.ProtoServiceDescriptorSupplier {
    RLEnvironmentServiceBaseDescriptorSupplier() {}

    @java.lang.Override
    public com.google.protobuf.Descriptors.FileDescriptor getFileDescriptor() {
      return rl_env.Env.getDescriptor();
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.ServiceDescriptor getServiceDescriptor() {
      return getFileDescriptor().findServiceByName("RLEnvironmentService");
    }
  }

  private static final class RLEnvironmentServiceFileDescriptorSupplier
      extends RLEnvironmentServiceBaseDescriptorSupplier {
    RLEnvironmentServiceFileDescriptorSupplier() {}
  }

  private static final class RLEnvironmentServiceMethodDescriptorSupplier
      extends RLEnvironmentServiceBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoMethodDescriptorSupplier {
    private final java.lang.String methodName;

    RLEnvironmentServiceMethodDescriptorSupplier(java.lang.String methodName) {
      this.methodName = methodName;
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.MethodDescriptor getMethodDescriptor() {
      return getServiceDescriptor().findMethodByName(methodName);
    }
  }

  private static volatile io.grpc.ServiceDescriptor serviceDescriptor;

  public static io.grpc.ServiceDescriptor getServiceDescriptor() {
    io.grpc.ServiceDescriptor result = serviceDescriptor;
    if (result == null) {
      synchronized (RLEnvironmentServiceGrpc.class) {
        result = serviceDescriptor;
        if (result == null) {
          serviceDescriptor = result = io.grpc.ServiceDescriptor.newBuilder(SERVICE_NAME)
              .setSchemaDescriptor(new RLEnvironmentServiceFileDescriptorSupplier())
              .addMethod(getResetMethod())
              .addMethod(getStepMethod())
              .build();
        }
      }
    }
    return result;
  }
}
