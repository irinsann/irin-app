package im.irin.app;

final class NativeRuntime {
    static { System.loadLibrary("irin_runtime"); }
    private static native String architecture();
    static void verify() { if (!"arm64-v8a".equals(architecture())) throw new IllegalStateException("Irin requires ARM64"); }
}
