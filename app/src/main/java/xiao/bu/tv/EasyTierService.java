package xiao.bu.tv;

import android.app.Service;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import com.easytier.jni.EasyTierJNI;

/** Owns the VpnService TUN device and the in-process EasyTier kernel instance. */
public class EasyTierService extends VpnService {
    private static final String TAG = "EasyTierService";
    private static final int IP_WAIT_ROUNDS = 40;
    private static final long IP_WAIT_INTERVAL_MS = 500L;
    private static final long POLL_INTERVAL_MS = 5000L;

    private ParcelFileDescriptor tun;
    private volatile boolean stopped;
    private Thread worker;
    private String appliedRoutes = "";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (worker != null && worker.isAlive()) return START_STICKY;
        stopped = false;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                runSession();
            }
        }, "easytier-session");
        worker.start();
        return START_STICKY;
    }

    private void runSession() {
        if (!EasyTier.systemSupported()) {
            fail(EasyTier.unsupportedReason());
            return;
        }
        EasyTierConfig config = EasyTierConfig.load(this);
        String toml = config.toToml(EasyTier.INSTANCE);
        int result;
        try {
            result = EasyTierJNI.runNetworkInstance(toml);
        } catch (Throwable error) {
            fail("EasyTier 内核启动异常: " + describe(error));
            return;
        }
        if (result != 0) {
            fail("EasyTier 内核启动失败: " + lastError());
            return;
        }

        EasyTier.Info info = waitForAddress();
        if (stopped) return;
        if (info == null) {
            fail("15 秒内没有拿到虚拟 IP，请检查网络名称、网络密码和初始节点");
            stopKernel();
            return;
        }
        if (!establish(info)) {
            fail("VPN 接口创建失败（可能没有授权 VPN 权限）");
            stopKernel();
            return;
        }
        appliedRoutes = joinRoutes(info.routes);
        EasyTier.setNetwork(info.virtualIp, info.routes.size());
        EasyTier.setState(EasyTier.STATE_RUNNING, "已连接 " + info.virtualIp);

        while (!stopped) {
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException interrupted) {
                break;
            }
            if (stopped) break;
            EasyTier.Info latest = queryInfo();
            if (latest == null) continue;
            if (!latest.running) {
                fail("EasyTier 实例已停止: " + (latest.error.length() == 0 ? "未知原因" : latest.error));
                return;
            }
            if (latest.virtualIp.length() > 0) {
                EasyTier.setNetwork(latest.virtualIp, latest.routes.size());
            }
            String routes = joinRoutes(latest.routes);
            if (!routes.equals(appliedRoutes) && latest.routes.size() > 0) {
                if (!establish(latest)) {
                    fail("更新 VPN 路由失败");
                    return;
                }
                appliedRoutes = routes;
                EasyTier.setNetwork(latest.virtualIp, latest.routes.size());
                EasyTier.setState(EasyTier.STATE_RUNNING, "已连接 " + latest.virtualIp);
            }
        }
    }

    private EasyTier.Info waitForAddress() {
        for (int i = 0; i < IP_WAIT_ROUNDS && !stopped; i++) {
            EasyTier.Info info = queryInfo();
            if (info != null) {
                if (!info.running) return null;
                if (info.virtualIp.length() > 0) return info;
            }
            try {
                Thread.sleep(IP_WAIT_INTERVAL_MS);
            } catch (InterruptedException interrupted) {
                return null;
            }
        }
        return null;
    }

    private EasyTier.Info queryInfo() {
        try {
            String json = EasyTierJNI.collectNetworkInfos(10);
            return EasyTier.Info.parse(json, EasyTier.INSTANCE);
        } catch (Throwable error) {
            Log.w(TAG, "collectNetworkInfos failed", error);
            return null;
        }
    }

    private boolean establish(EasyTier.Info info) {
        closeTun();
        String address = info.virtualIp;
        int slash = address.indexOf('/');
        if (slash <= 0) return false;
        String ip = address.substring(0, slash);
        int prefix;
        try {
            prefix = Integer.parseInt(address.substring(slash + 1));
        } catch (NumberFormatException invalid) {
            prefix = 24;
        }
        try {
            Builder builder = new Builder();
            builder.setSession("TVLive EasyTier");
            builder.addAddress(ip, prefix);
            if (Build.VERSION.SDK_INT >= 21) builder.setMtu(1420);
            for (String cidr : info.routes) {
                String[] parts = cidr.split("/");
                if (parts.length != 2) continue;
                try {
                    builder.addRoute(parts[0], Integer.parseInt(parts[1]));
                } catch (Throwable ignored) {
                }
            }
            tun = builder.establish();
            if (tun == null) return false;
            int fd = tun.getFd();
            int result = EasyTierJNI.setTunFd(EasyTier.INSTANCE, fd);
            if (result != 0) {
                Log.w(TAG, "setTunFd failed: " + lastError());
                return false;
            }
            Log.i(TAG, "tun attached: " + ip + "/" + prefix + " routes=" + info.routes);
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "establish failed", error);
            closeTun();
            return false;
        }
    }

    private void closeTun() {
        if (tun == null) return;
        try {
            tun.close();
        } catch (Throwable ignored) {
        }
        tun = null;
    }

    private void stopKernel() {
        try {
            EasyTierJNI.deleteNetworkInstance(EasyTier.INSTANCE);
        } catch (Throwable ignored) {
        }
    }

    private void fail(String message) {
        Log.w(TAG, message);
        EasyTier.setState(EasyTier.STATE_ERROR, message);
        closeTun();
        stopKernel();
        stopped = true;
        stopSelf();
    }

    private static String joinRoutes(java.util.List<String> routes) {
        StringBuilder builder = new StringBuilder();
        for (String route : routes) builder.append(route).append(';');
        return builder.toString();
    }

    private static String lastError() {
        try {
            String error = EasyTierJNI.getLastError();
            return error == null || error.length() == 0 ? "未知错误" : error;
        } catch (Throwable ignored) {
            return "未知错误";
        }
    }

    private static String describe(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0 ? error.getClass().getName() : message;
    }

    @Override
    public void onRevoke() {
        EasyTier.setState(EasyTier.STATE_ERROR, "VPN 授权已被系统收回");
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopped = true;
        closeTun();
        stopKernel();
        if (EasyTier.STATE_RUNNING.equals(EasyTier.state())) {
            EasyTier.setState(EasyTier.STATE_IDLE, "已断开");
        }
        super.onDestroy();
    }
}
