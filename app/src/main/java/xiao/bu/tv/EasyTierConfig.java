package xiao.bu.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Persistent EasyTier settings plus the TOML document handed to the kernel. */
final class EasyTierConfig {
    static final String PREFS = "tvlive_easytier";
    static final int MAX_PEERS = 3;

    boolean dhcp = true;
    String ipv4 = "";
    int prefix = 24;
    String networkName = "";
    String networkSecret = "";
    final List<String> nodes = new ArrayList<String>();
    /** 本机所在局域网网段（子网代理），如 192.168.2.0/24；留空则不代理。 */
    String lanCidr = "";
    boolean autoConnect = true;

    static EasyTierConfig load(Context context) {
        EasyTierConfig config = new EasyTierConfig();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        config.ipv4 = prefs.getString("ipv4", "");
        config.dhcp = config.ipv4.trim().length() == 0;
        config.prefix = prefs.getInt("prefix", 24);
        config.networkName = prefs.getString("network_name", "");
        config.networkSecret = prefs.getString("network_secret", "");
        config.autoConnect = prefs.getBoolean("auto_connect", true);
        config.lanCidr = normalizeCidr(prefs.getString("lan_cidr", ""));
        String raw = prefs.getString("nodes", "");
        if (raw != null && raw.length() > 0) {
            try {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length() && config.nodes.size() < MAX_PEERS; i++) {
                    String uri = array.optString(i, "").trim();
                    if (uri.length() > 0) config.nodes.add(uri);
                }
            } catch (Exception ignored) {
            }
        }
        return config;
    }

    void save(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONArray array = new JSONArray();
        for (String node : nodes) array.put(node);
        prefs.edit()
                .putBoolean("dhcp", dhcp)
                .putString("ipv4", ipv4)
                .putInt("prefix", prefix)
                .putString("network_name", networkName)
                .putString("network_secret", networkSecret)
                .putBoolean("auto_connect", autoConnect)
                .putString("lan_cidr", lanCidr)
                .putString("nodes", array.toString())
                .apply();
    }

    void applyJson(JSONObject json) {
        ipv4 = json.optString("ipv4", ipv4).trim();
        if (ipv4.indexOf('/') > 0) {
            String[] parts = ipv4.split("/");
            if (parts.length == 2) {
                ipv4 = parts[0].trim();
                try {
                    prefix = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException invalid) {
                    prefix = 24;
                }
            }
        }
        dhcp = ipv4.length() == 0;
        prefix = json.optInt("prefix", prefix);
        if (prefix < 1 || prefix > 32) prefix = 24;
        networkName = json.optString("networkName", networkName).trim();
        networkSecret = json.optString("networkSecret", networkSecret).trim();
        if (json.has("nodes")) {
            nodes.clear();
            JSONArray array = json.optJSONArray("nodes");
            if (array != null) {
                for (int i = 0; i < array.length() && nodes.size() < MAX_PEERS; i++) {
                    String uri = array.optString(i, "").trim();
                    if (uri.length() > 0) nodes.add(uri);
                }
            }
        }
        if (json.has("lanCidr")) lanCidr = normalizeCidr(json.optString("lanCidr", lanCidr));
        if (json.has("autoConnect")) autoConnect = json.optBoolean("autoConnect", autoConnect);
    }

    JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("dhcp", dhcp);
            json.put("staticAddress", staticAddress());
            json.put("ipv4", ipv4);
            json.put("prefix", prefix);
            json.put("networkName", networkName);
            json.put("networkSecret", networkSecret);
            JSONArray array = new JSONArray();
            for (String node : nodes) array.put(node);
            json.put("nodes", array);
            json.put("lanCidr", lanCidr);
            json.put("autoConnect", autoConnect);
        } catch (Exception ignored) {
        }
        return json;
    }

    String toToml(String instanceName) {
        StringBuilder builder = new StringBuilder(512);
        builder.append("# TVLive EasyTier instance\n");
        builder.append("instance_name = \"").append(escape(instanceName)).append("\"\n");
        builder.append("hostname = \"").append(escape(instanceName)).append("-tv\"\n");
        if (ipv4.length() == 0) {
            builder.append("dhcp = true\n");
        } else {
            builder.append("ipv4 = \"").append(escape(ipv4)).append('/').append(prefix)
                    .append("\"\n");
        }
        builder.append("listeners = [\"tcp://0.0.0.0:11010\", \"udp://0.0.0.0:11010\"]\n");
        builder.append("\n[network_identity]\n");
        builder.append("network_name = \"").append(escape(networkName)).append("\"\n");
        if (networkSecret.length() > 0) {
            builder.append("network_secret = \"").append(escape(networkSecret)).append("\"\n");
        }
        for (String node : nodes) {
            String uri = node.indexOf("://") >= 0 ? node : "udp://" + node;
            builder.append("\n[[peer]]\nuri = \"").append(escape(uri)).append("\"\n");
        }
        if (lanCidr.length() > 0) {
            builder.append("\n[[proxy_network]]\ncidr = \"").append(escape(lanCidr)).append("\"\n");
        }
        builder.append("\n[flags]\nenable_encryption = true\n");
        return builder.toString();
    }

    /** 留空 DHCP 时的兜底地址：稳定生成 10.144.144.x/24，点击后长期不变。 */
    static String autoAddress(android.content.Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int octet = prefs.getInt("auto_ipv4_octet", 0);
        if (octet < 2 || octet > 254) {
            String seed = android.provider.Settings.Secure.getString(
                    context.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            int hash = seed == null ? 0 : (seed.hashCode() & 0x7fffffff);
            octet = 2 + (hash % 250);
            prefs.edit().putInt("auto_ipv4_octet", octet).apply();
        }
        return "10.144.144." + octet + "/24";
    }

    /** 用指定 ip/prefix 生成 TOML（不改动已保存的手动地址配置）。 */
    String toTomlWithAddress(String instanceName, String addressWithPrefix) {
        String savedIpv4 = ipv4;
        int savedPrefix = prefix;
        try {
            int slash = addressWithPrefix.indexOf('/');
            if (slash > 0) {
                ipv4 = addressWithPrefix.substring(0, slash).trim();
                try {
                    prefix = Integer.parseInt(addressWithPrefix.substring(slash + 1).trim());
                } catch (NumberFormatException invalid) {
                    prefix = 24;
                }
            } else {
                ipv4 = addressWithPrefix.trim();
            }
            return toToml(instanceName);
        } finally {
            ipv4 = savedIpv4;
            prefix = savedPrefix;
        }
    }

    /** "" when DHCP, otherwise "ip/prefix" used for the TUN address. */
    String staticAddress() {
        if (ipv4 == null || ipv4.trim().length() == 0) return "";
        return ipv4.trim() + "/" + (prefix < 1 || prefix > 32 ? 24 : prefix);
    }

    /**
     * Accepts "192.168.2.0/24", "192.168.2.100/24" or "192.168.2.0"; always returns the
     * network base address with a prefix ("192.168.2.0/24"), or "" when it cannot be parsed.
     */
    static String normalizeCidr(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() == 0) return "";
        int prefix = 24;
        int slash = value.indexOf('/');
        if (slash > 0) {
            try {
                prefix = Integer.parseInt(value.substring(slash + 1).trim());
            } catch (NumberFormatException invalid) {
                return "";
            }
            value = value.substring(0, slash).trim();
            if (prefix < 1 || prefix > 32) return "";
        }
        String[] parts = value.split("\\.");
        if (parts.length != 4) return "";
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                octets[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException invalid) {
                return "";
            }
            if (octets[i] < 0 || octets[i] > 255) return "";
        }
        long address = ((long) octets[0] << 24) | ((long) octets[1] << 16)
                | ((long) octets[2] << 8) | octets[3];
        long mask = prefix == 0 ? 0L : (0xFFFFFFFFL << (32 - prefix));
        long network = address & mask;
        return String.format(Locale.US, "%d.%d.%d.%d/%d",
                (network >>> 24) & 0xFFL, (network >>> 16) & 0xFFL,
                (network >>> 8) & 0xFFL, network & 0xFFL, prefix);
    }

    static String normalizeNode(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() == 0) return "";
        if (value.indexOf("://") >= 0) return value;
        return "udp://" + value;
    }

    static boolean looksValidNode(String uri) {
        if (uri == null) return false;
        String lower = uri.toLowerCase(Locale.US);
        return lower.startsWith("udp://") || lower.startsWith("tcp://")
                || lower.startsWith("wg://") || lower.startsWith("wss://")
                || lower.startsWith("ws://");
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
