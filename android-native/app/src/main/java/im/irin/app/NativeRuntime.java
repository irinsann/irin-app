package im.irin.app;

final class NativeRuntime {
    static { System.loadLibrary("irin_runtime"); }
    private static native String architecture();
    static void verify() { if (!java.util.Arrays.asList("arm64-v8a", "armeabi-v7a", "x86", "x86_64").contains(architecture())) throw new IllegalStateException("Unsupported Irin ABI"); }
}
