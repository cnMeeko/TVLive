package xiao.bu.tv;

import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import com.easytier.jni.EasyTierJNI;

/** Owns the VpnService TUN device and the in-process EasyTier kernel instance. */
public class EasyTierService extends VpnService {
    private static final String TAG = "EasyTierService";
    private static final long IP_WAIT_INTERVAL_MS = 500L;
    private static final long IP_WAIT_LIMIT_MS = 150000L;
    private static final long MANUAL_FALLBACK_MS = 8000L;
    private static final long DHCP_FALLBACK_MS = 20000L;
    private static final long POLL_INTERVAL_MS = 5000L;

    private ParcelFileDescriptor tun;
    private volatile boolean stopped;
    private Thread worker;
    private String appliedRoutes = "";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (worker != null && worker.isAlive()) return START_STICKY;
        stopped = false;
        EasyTier.log("服务启动 onStartCommand");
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
        if (!EasyTier.kernelLoaded()) {
            fail("EasyTier 内核未加载（安装包不含内核库）");
            return;
        }
        EasyTierConfig config = EasyTierConfig.load(this);
        String toml = config.toToml(EasyTier.INSTANCE);
        String manual = config.staticAddress();
        final String autoAddress = manual.length() == 0 ? EasyTierConfig.autoAddress(this) : "";
        EasyTier.log("配置: network=" + config.networkName + " nodes=" + config.nodes.size()
                + " mode=" + (manual.length() > 0 ? "手动 " + manual : "DHCP → 失败后自动 " + autoAddress));
        EasyTier.log("子网代理: " + (config.lanCidr == null || config.lanCidr.length() == 0
                ? "未启用（本机网段为空）" : config.lanCidr));
        // 保证干净启动：若上一次的实例还没清掉，先删掉再按新配置拉起。
        try {
            EasyTierJNI.deleteNetworkInstance(EasyTier.INSTANCE);
        } catch (Throwable ignored) {
        }
        int result;
        try {
            result = EasyTierJNI.runNetworkInstance(toml);
        } catch (Throwable error) {
            fail("EasyTier 内核启动异常: " + describe(error));
            return;
        }
        if (result != 0) {
            fail("EasyTier 内核启动失败(" + result + "): " + lastError());
            return;
        }
        EasyTier.log("内核实例已启动: " + EasyTier.INSTANCE);

        long startedAt = System.currentTimeMillis();
        boolean attached = false;
        boolean dhcpHinted = false;
        boolean autoFallback = false;
        while (!stopped) {
            EasyTier.Info info = queryInfo();
            if (info != null && info.found) {
                if (!info.running) {
                    fail("EasyTier 实例已停止: " + (info.error.length() == 0 ? "未知原因" : info.error));
                    return;
                }
                if (info.virtualIp.length() > 0) {
                    if (establish(info.virtualIp, info.routes)) {
                        attached = true;
                        appliedRoutes = joinRoutes(info.routes);
                        EasyTier.setNetwork(info.virtualIp, info.routes.size());
                        EasyTier.setState(EasyTier.STATE_RUNNING, "已连接 " + info.virtualIp);
                        EasyTier.log("VPN 已建立: " + info.virtualIp + " routes=" + info.routes);
                        break;
                    }
                    fail("VPN 接口创建失败（VPN 授权可能没给到）");
                    return;
                }
            }
            long elapsed = System.currentTimeMillis() - startedAt;
            if (manual.length() > 0 && elapsed > MANUAL_FALLBACK_MS) {
                if (establish(manual, emptyRoutes())) {
                    attached = true;
                    appliedRoutes = "";
                    EasyTier.setNetwork(manual, 0);
                    EasyTier.setState(EasyTier.STATE_RUNNING, "已连接 " + manual + "（自定义地址）");
                    EasyTier.log("用自定义地址建立 VPN: " + manual);
                    break;
                }
            }
            if (manual.length() == 0 && !autoFallback && !dhcpHinted
                    && elapsed > DHCP_FALLBACK_MS + 3000L) {
                dhcpHinted = true;
                EasyTier.log("DHCP 30 秒仍未分配虚拟 IP：该网络可能没有 DHCP 服务。"
                        + "请把虚拟 IPv4 改成手动地址（如 10.144.144.10，同网内各设备不能重复）");
                EasyTier.setState(EasyTier.STATE_CONNECTING,
                        "DHCP 未分配到地址…（如网络没有 DHCP 服务，请改填手动虚拟 IPv4）");
            }
            if (manual.length() == 0 && !autoFallback && elapsed > DHCP_FALLBACK_MS) {
                autoFallback = true;
                EasyTier.log("DHCP " + (DHCP_FALLBACK_MS / 1000)
                        + " 秒没有分配地址，改用自动地址 " + autoAddress + " 重新启动实例");
                try {
                    EasyTierJNI.deleteNetworkInstance(EasyTier.INSTANCE);
                } catch (Throwable ignored) {
                }
                try {
                    Thread.sleep(800L);
                } catch (InterruptedException interrupted) {
                    return;
                }
                String fallbackToml = config.toTomlWithAddress(EasyTier.INSTANCE, autoAddress);
                int retry;
                try {
                    retry = EasyTierJNI.runNetworkInstance(fallbackToml);
                } catch (Throwable error) {
                    fail("改用自动地址启动失败: " + describe(error));
                    return;
                }
                if (retry != 0) {
                    fail("改用自动地址启动失败(" + retry + "): " + lastError());
                    return;
                }
                EasyTier.setState(EasyTier.STATE_CONNECTING,
                        "DHCP 未分配到地址，已改用自动地址 " + autoAddress);
                startedAt = System.currentTimeMillis();
                continue;
            }
            if (elapsed > IP_WAIT_LIMIT_MS) {
                fail(manual.length() == 0
                        ? "150 秒内 DHCP 没有分配虚拟 IP：该网络可能没有 DHCP 服务，"
                        + "请改成手动虚拟 IPv4（例如 10.144.144.10，同网内每台设备不能重复）"
                        : "150 秒内没有拿到虚拟 IP，请检查网络名称、网络密码和初始节点");
                return;
            }
            if ((elapsed % 5000L) < IP_WAIT_INTERVAL_MS) {
                EasyTier.setState(EasyTier.STATE_CONNECTING,
                        "内核已启动，等待虚拟 IP…（" + (elapsed / 1000) + " 秒）");
            }
            try {
                Thread.sleep(IP_WAIT_INTERVAL_MS);
            } catch (InterruptedException interrupted) {
                return;
            }
        }
        if (!attached || stopped) return;

        long lastHeartbeat = 0L;
        while (!stopped) {
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException interrupted) {
                break;
            }
            if (stopped) break;
            EasyTier.Info latest = queryInfo();
            if (latest == null || !latest.found) {
                long now = System.currentTimeMillis();
                if (now - lastHeartbeat > 20000L) {
                    lastHeartbeat = now;
                    EasyTier.log("轮询未取到实例状态（内核可能仍在重连）");
                }
                continue;
            }
            if (!latest.running) {
                fail("EasyTier 实例已停止: "
                        + (latest.error.length() == 0 ? "未知原因" : latest.error));
                return;
            }
            String routes = joinRoutes(latest.routes);
            if (!latest.virtualIp.equals(EasyTier.virtualIp())) {
                EasyTier.setNetwork(latest.virtualIp, latest.routes.size());
                EasyTier.log("虚拟 IP 变化: " + latest.virtualIp);
            }
            if (!routes.equals(appliedRoutes) && latest.routes.size() > 0) {
                if (!establish(latest.virtualIp, latest.routes)) {
                    fail("更新 VPN 路由失败");
                    return;
                }
                appliedRoutes = routes;
                EasyTier.setNetwork(latest.virtualIp, latest.routes.size());
                EasyTier.setState(EasyTier.STATE_RUNNING, "已连接 " + latest.virtualIp);
                EasyTier.log("路由已更新: " + routes);
            }
        }
    }

    private EasyTier.Info queryInfo() {
        try {
            String json = EasyTierJNI.collectNetworkInfos(10);
            return EasyTier.Info.parse(json, EasyTier.INSTANCE);
        } catch (Throwable error) {
            Log.w(TAG, "collectNetworkInfos failed", error);
            EasyTier.log("collectNetworkInfos 异常: " + describe(error));
            return null;
        }
    }

    private boolean establish(String address, java.util.List<String> routes) {
        if (address == null || address.length() == 0) return false;
        closeTun();
        int slash = address.indexOf('/');
        String ip = slash > 0 ? address.substring(0, slash) : address;
        int prefix = 24;
        if (slash > 0) {
            try {
                prefix = Integer.parseInt(address.substring(slash + 1));
            } catch (NumberFormatException invalid) {
                prefix = 24;
            }
        }
        try {
            Builder builder = new Builder();
            builder.setSession("TVLive EasyTier");
            builder.addAddress(ip, prefix);
            if (Build.VERSION.SDK_INT >= 21) builder.setMtu(1420);
            for (String cidr : routes) {
                String[] parts = cidr.split("/");
                if (parts.length != 2) continue;
                try {
                    builder.addRoute(parts[0], Integer.parseInt(parts[1]));
                } catch (Throwable ignored) {
                }
            }
            tun = builder.establish();
            if (tun == null) {
                EasyTier.log("establish 返回 null（VPN 未授权）");
                return false;
            }
            int fd = tun.getFd();
            int result = EasyTierJNI.setTunFd(EasyTier.INSTANCE, fd);
            if (result != 0) {
                EasyTier.log("setTunFd 失败(" + result + "): " + lastError());
                closeTun();
                return false;
            }
            EasyTier.log("tun 已注入: " + ip + "/" + prefix + " fd=" + fd + " 路由 " + routes.size() + " 条");
            return true;
        } catch (Throwable error) {
            EasyTier.log("establish 异常: " + describe(error));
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
        EasyTier.log("失败: " + message);
        EasyTier.setState(EasyTier.STATE_ERROR, message);
        closeTun();
        stopKernel();
        stopped = true;
        stopSelf();
    }

    private static java.util.List<String> emptyRoutes() {
        return new java.util.ArrayList<String>();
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
        if (message != null && message.length() > 0) return message;
        return error.getClass().getName();
    }

    @Override
    public void onRevoke() {
        EasyTier.log("VPN 授权被收回");
        EasyTier.setState(EasyTier.STATE_ERROR, "VPN 授权已被系统收回");
        stopSelf();
    }

    @Override
    public void onDestroy() {
        EasyTier.log("服务销毁");
        stopped = true;
        closeTun();
        stopKernel();
        if (EasyTier.STATE_RUNNING.equals(EasyTier.state())) {
            EasyTier.setState(EasyTier.STATE_IDLE, "已断开");
        }
        super.onDestroy();
    }
}
