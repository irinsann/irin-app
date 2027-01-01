package im.irin.app;

final class NativeRuntime {
    static { System.loadLibrary("irin_runtime"); }
    static native String architecture();
    static void verify() { if (!"arm64-v8a".equals(architecture()) && !(BuildConfig.DEBUG && "x86_64".equals(architecture()))) throw new IllegalStateException("Unsupported Irin ABI"); }
}
