package xiao.bu.tv;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;

/** Invisible helper that asks the system for VPN permission, then starts the service. */
public class EasyTierPrepActivity extends Activity {
    private static final int REQUEST_VPN = 2401;

    private boolean started;
    private boolean asked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EasyTier.log("授权页创建");
        if (hasPermission()) {
            startEasyTier();
            return;
        }
        ask();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (started) return;
        if (hasPermission()) startEasyTier();
    }

    private boolean hasPermission() {
        try {
            return VpnService.prepare(this) == null;
        } catch (Throwable error) {
            EasyTier.log("检查 VPN 权限异常: " + error);
            return false;
        }
    }

    private void ask() {
        if (asked) return;
        asked = true;
        Intent prepare;
        try {
            prepare = VpnService.prepare(this);
        } catch (Throwable error) {
            EasyTier.setState(EasyTier.STATE_ERROR, "无法检查 VPN 权限: " + error);
            finish();
            return;
        }
        if (prepare == null) {
            startEasyTier();
            return;
        }
        try {
            startActivityForResult(prepare, REQUEST_VPN);
        } catch (Throwable error) {
            EasyTier.setState(EasyTier.STATE_ERROR, "无法请求 VPN 权限: " + error);
            EasyTier.log("请求 VPN 权限失败: " + error);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_VPN) return;
        EasyTier.log("VPN 授权结果: " + resultCode);
        if (resultCode == RESULT_OK || hasPermission()) {
            startEasyTier();
        } else {
            EasyTier.setState(EasyTier.STATE_ERROR, "未授权 VPN 权限，EasyTier 未连接");
            EasyTier.log("用户拒绝 VPN 授权");
            finish();
        }
    }

    private void startEasyTier() {
        if (started) return;
        started = true;
        try {
            startService(new Intent(this, EasyTierService.class));
            EasyTier.log("已请求启动 EasyTierService");
        } catch (Throwable error) {
            EasyTier.setState(EasyTier.STATE_ERROR, "启动 EasyTier 服务失败: " + error);
            EasyTier.log("startService 失败: " + error);
        }
        finish();
    }
}
