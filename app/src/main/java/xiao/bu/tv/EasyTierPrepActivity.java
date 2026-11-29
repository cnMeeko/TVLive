package xiao.bu.tv;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;

/** Invisible helper that asks the system for VPN permission, then starts the service. */
public class EasyTierPrepActivity extends Activity {
    private static final int REQUEST_VPN = 2401;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
            finish();
            return;
        }
        try {
            startActivityForResult(prepare, REQUEST_VPN);
        } catch (Throwable error) {
            EasyTier.setState(EasyTier.STATE_ERROR, "无法请求 VPN 权限: " + error);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_VPN) return;
        if (resultCode == RESULT_OK) {
            startEasyTier();
        } else {
            EasyTier.setState(EasyTier.STATE_ERROR, "未授权 VPN 权限，EasyTier 未连接");
        }
        finish();
    }

    private void startEasyTier() {
        try {
            startService(new Intent(this, EasyTierService.class));
        } catch (Throwable error) {
            EasyTier.setState(EasyTier.STATE_ERROR, "启动 EasyTier 服务失败: " + error);
        }
    }
}
