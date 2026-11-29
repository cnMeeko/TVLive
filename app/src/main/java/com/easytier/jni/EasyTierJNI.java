package com.easytier.jni;

/**
 * Java port of the official EasyTier Android JNI wrapper
 * (easytier-contrib/easytier-android-jni): same class name, same native
 * symbols, so the prebuilt libeasytier_android_jni.so can be loaded directly.
 */
public final class EasyTierJNI {
    public interface ConfigServerEventCallback {
        void onEvent(String eventJson);
    }

    private static final boolean LOADED;

    static {
        boolean ok;
        try {
            System.loadLibrary("easytier_android_jni");
            ok = true;
        } catch (Throwable error) {
            ok = false;
        }
        LOADED = ok;
    }

    private EasyTierJNI() {
    }

    public static boolean isLoaded() {
        return LOADED;
    }

    public static native int setTunFd(String instanceName, int fd);

    public static native int parseConfig(String config);

    public static native int runNetworkInstance(String config);

    public static native int startConfigServerClient(String url, String hostname,
            String machineId, boolean secureMode, ConfigServerEventCallback callback);

    public static native int stopConfigServerClient();

    public static native boolean isConfigServerClientConnected();

    public static native int retainNetworkInstance(String[] instanceNames);

    public static native int deleteNetworkInstance(String instanceName);

    public static native String collectNetworkInfos(int maxLength);

    public static native String listInstances(int maxLength);

    public static native String callJsonRpc(String serviceName, String methodName,
            String domainName, String payloadJson);

    public static native String getLastError();

    public static int stopAllInstances() {
        return retainNetworkInstance(null);
    }
}
