package xiao.bu.tv;

import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.util.Log;

import com.easytier.jni.EasyTierJNI;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Shared EasyTier state, status reporting and connect/disconnect entry points. */
final class EasyTier {
    static final String INSTANCE = "tvlive";
    static final int MIN_SDK = 21;

    static final String STATE_IDLE = "idle";
    static final String STATE_CONNECTING = "connecting";
    static final String STATE_RUNNING = "running";
    static final String STATE_ERROR = "error";
    static final String STATE_UNSUPPORTED = "unsupported";

    private static final String LOG_TAG = "TVLiveEasyTier";
    private static final int LOG_MAX = 70;
    private static final ArrayDeque<String> LOG_LINES = new ArrayDeque<String>();

    private static volatile String state = STATE_IDLE;
    private static volatile String message = "未连接";
    private static volatile String virtualIp = "";
    private static volatile int routeCount = 0;

    private EasyTier() {
    }

    static String state() {
        return state;
    }

    static String message() {
        return message;
    }

    static String virtualIp() {
        return virtualIp;
    }

    static int routeCount() {
        return routeCount;
    }

    static synchronized void setState(String next, String text) {
        state = next;
        message = text;
        if (STATE_IDLE.equals(next) || STATE_UNSUPPORTED.equals(next)) {
            virtualIp = "";
            routeCount = 0;
        }
    }

    static synchronized void setNetwork(String ip, int routes) {
        virtualIp = ip == null ? "" : ip;
        routeCount = routes;
    }

    /** Appends one diagnostic line (also goes to logcat tag TVLiveEasyTier). */
    static void log(String line) {
        if (line == null) return;
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String entry = stamp + " " + line;
        try {
            Log.i(LOG_TAG, line);
        } catch (Throwable ignored) {
        }
        synchronized (LOG_LINES) {
            LOG_LINES.addLast(entry);
            while (LOG_LINES.size() > LOG_MAX) LOG_LINES.removeFirst();
        }
    }

    static boolean kernelLoaded() {
        try {
            return EasyTierJNI.isLoaded();
        } catch (Throwable error) {
            return false;
        }
    }

    static boolean systemSupported() {
        return Build.VERSION.SDK_INT >= MIN_SDK;
    }

    /** Reasons why EasyTier cannot run in this build / on this device. */
    static String unsupportedReason() {
        if (!kernelLoaded()) {
            return "当前安装包不含 EasyTier 内核，请下载带 EasyTier 的安装包";
        }
        if (!systemSupported()) {
            return "设备系统为 Android " + Build.VERSION.SDK_INT
                    + "，EasyTier 需要 Android 5.0（API 21）及以上，配置已保存但无法连接";
        }
        return "";
    }

    static JSONObject statusJson(Context context) {
        JSONObject json = new JSONObject();
        try {
            EasyTierConfig config = EasyTierConfig.load(context);
            json.put("available", BuildConfig.HAS_EASYTIER);
            json.put("supported", kernelLoaded() && systemSupported());
            json.put("kernel", kernelLoaded());
            json.put("sdkInt", Build.VERSION.SDK_INT);
            json.put("state", state);
            json.put("message", message);
            json.put("running", STATE_RUNNING.equals(state) || STATE_CONNECTING.equals(state));
            json.put("virtualIp", virtualIp);
            json.put("routeCount", routeCount);
            json.put("config", config.toJson());
            JSONArray log = new JSONArray();
            synchronized (LOG_LINES) {
                for (String line : LOG_LINES) log.put(line);
            }
            json.put("log", log);
            String reason = unsupportedReason();
            if (reason.length() > 0) json.put("reason", reason);
        } catch (Exception ignored) {
        }
        return json;
    }

    /** Saves nothing: caller persists the config first, then calls this. */
    static void connect(Context context) {
        String reason = unsupportedReason();
        if (reason.length() > 0) {
            setState(STATE_UNSUPPORTED, reason);
            return;
        }
        setState(STATE_CONNECTING, "正在连接…");
        log("准备发起连接");
        Intent intent = new Intent(context, EasyTierPrepActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Throwable error) {
            setState(STATE_ERROR, "无法发起连接: " + error);
            log("启动授权页失败: " + error);
        }
    }

    /** Reconnects automatically when the app starts, if a network is configured. */
    static void autoConnect(Context context) {
        if (unsupportedReason().length() > 0) return;
        if (STATE_RUNNING.equals(state) || STATE_CONNECTING.equals(state)) return;
        Context app = context.getApplicationContext();
        EasyTierConfig config = EasyTierConfig.load(app);
        if (!config.autoConnect) {
            log("自动连接已关闭，跳过");
            return;
        }
        if (config.networkName == null || config.networkName.trim().length() == 0) {
            log("未配置网络名称，跳过自动连接");
            return;
        }
        log("软件启动，自动连接 EasyTier");
        setState(STATE_CONNECTING, "正在自动连接…");
        try {
            if (VpnService.prepare(app) == null) {
                app.startService(new Intent(app, EasyTierService.class));
                log("已自动启动 EasyTierService");
            } else {
                Intent prep = new Intent(app, EasyTierPrepActivity.class);
                prep.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(prep);
                log("尚未授权 VPN，弹出系统授权页");
            }
        } catch (Throwable error) {
            setState(STATE_ERROR, "自动连接失败: " + error);
            log("自动连接启动异常: " + error);
        }
    }

    static void disconnect(Context context) {
        try {
            context.stopService(new Intent(context, EasyTierService.class));
        } catch (Throwable ignored) {
        }
        setState(STATE_IDLE, "已断开");
        log("已断开");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    EasyTierJNI.deleteNetworkInstance(INSTANCE);
                } catch (Throwable ignored) {
                }
            }
        }, "easytier-stop").start();
    }

    /** Minimal view over EasyTierJNI.collectNetworkInfos() for one instance. */
    static final class Info {
        boolean found;
        boolean running;
        String error = "";
        String virtualIp = "";
        final List<String> routes = new ArrayList<String>();

        static Info parse(String json, String instance) {
            Info info = new Info();
            if (json == null || json.length() == 0) return info;
            try {
                JSONObject root = new JSONObject(json);
                JSONObject container = root;
                JSONObject mapObject = root.optJSONObject("map");
                if (mapObject != null) container = mapObject;
                JSONObject node = container.optJSONObject(instance);
                if (node == null) node = root.optJSONObject(instance);
                if (node == null) {
                    Iterator<String> keys = container.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        JSONObject candidate = container.optJSONObject(key);
                        if (candidate != null && looksLikeInstance(candidate)) {
                            node = candidate;
                            break;
                        }
                    }
                }
                if (node == null) return info;
                info.found = true;
                info.running = node.optBoolean("running", true);
                info.error = node.optString("error_msg", node.optString("errorMsg", ""));
                info.virtualIp = readVirtualIp(node);
                int selfPeerId = readPeerId(node);
                JSONArray routes = node.optJSONArray("routes");
                if (routes != null) {
                    for (int i = 0; i < routes.length(); i++) {
                        JSONObject route = routes.optJSONObject(i);
                        if (route == null) continue;
                        // 本机自己的子网代理不需要写进本机 TUN 路由，否则本机访问
                        // 自己局域网（如 192.168.2.x）会被塞回隧道。
                        int peerId = route.optInt("peer_id", route.optInt("peerId", -1));
                        if (selfPeerId >= 0 && peerId == selfPeerId) continue;
                        JSONArray cidrs = route.optJSONArray("proxy_cidrs");
                        if (cidrs == null) cidrs = route.optJSONArray("proxyCidrs");
                        if (cidrs == null) continue;
                        for (int j = 0; j < cidrs.length(); j++) {
                            String cidr = cidrs.optString(j, "").trim();
                            if (cidr.length() > 0 && !info.routes.contains(cidr)) {
                                info.routes.add(cidr);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            return info;
        }

        private static boolean looksLikeInstance(JSONObject candidate) {
            return candidate.has("my_node_info") || candidate.has("myNodeInfo")
                    || candidate.has("running") || candidate.has("error_msg")
                    || candidate.has("errorMsg") || candidate.has("routes");
        }

        private static int readPeerId(JSONObject node) {
            JSONObject my = node.optJSONObject("my_node_info");
            if (my == null) my = node.optJSONObject("myNodeInfo");
            if (my == null) return -1;
            return my.optInt("peer_id", my.optInt("peerId", -1));
        }

        private static String readVirtualIp(JSONObject node) {
            JSONObject my = node.optJSONObject("my_node_info");
            if (my == null) my = node.optJSONObject("myNodeInfo");
            if (my == null) return "";
            JSONObject inet = my.optJSONObject("virtual_ipv4");
            if (inet == null) inet = my.optJSONObject("virtualIpv4");
            if (inet == null) return "";
            int length = inet.optInt("network_length", inet.optInt("networkLength", 24));
            JSONObject address = inet.optJSONObject("address");
            long addr = -1;
            if (address != null) {
                addr = address.optLong("addr", -1);
            } else {
                String text = inet.optString("address", "");
                if (text.indexOf('.') >= 0) {
                    return text.indexOf('/') >= 0 ? text : text + "/" + length;
                }
            }
            if (addr < 0) return "";
            String ip = ((addr >> 24) & 0xFF) + "." + ((addr >> 16) & 0xFF) + "."
                    + ((addr >> 8) & 0xFF) + "." + (addr & 0xFF);
            return ip + "/" + length;
        }
    }
}
