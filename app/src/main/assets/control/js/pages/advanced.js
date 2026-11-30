var videoRenderModeSaving = false, videoRenderModeStateAfter = -1;
function renderVideoRenderMode() {
  var input = document.getElementById("videoRenderMode");
  if (!input) return;
  if (!videoRenderModeSaving && stateRequestSequence > videoRenderModeStateAfter) input.value = state.settings.videoRenderMode || "surface";
  input.disabled = videoRenderModeSaving;
}
function saveVideoRenderMode() {
  if (videoRenderModeSaving || !state || !state.settings) return;
  var value = document.getElementById("videoRenderMode").value;
  videoRenderModeSaving = true;
  renderVideoRenderMode();
  api("/api/settings", {videoRenderMode: value}, function(error) {
    videoRenderModeStateAfter = stateRequestSequence;
    videoRenderModeSaving = false;
    if (!error) state.settings.videoRenderMode = value;
    document.getElementById("videoRenderMode").value = state.settings.videoRenderMode || "surface";
    renderVideoRenderMode();
    toast(error ? error.message : "渲染方式已保存，正在重新加载", !!error);
    refresh();
  });
}
var continuousTsSaving=false,continuousTsStateAfter=-1;
function saveContinuousTs(){
  if(continuousTsSaving||!state||!state.settings||typeof state.settings.continuousTsEnabled!=="boolean")return;
  var input=document.getElementById("continuousTsEnabled"),value=input.value==="true";
  continuousTsSaving=true;input.disabled=true;
  api("/api/settings",{continuousTsEnabled:value},function(error){
    continuousTsStateAfter=stateRequestSequence;continuousTsSaving=false;input.disabled=false;input.value=String(error?!value:value);
    if(!error&&state&&state.settings)state.settings.continuousTsEnabled=value;
    renderPageState();toast(error?error.message:"连续 TS 已"+(value?"开启":"关闭")+"，正在重新播放",!!error);refresh();
  });
}
var fullscreenSaving=false,fullscreenStateAfter=-1;
function saveFullscreenStartup(){
  if(fullscreenSaving||!state||!state.settings||typeof state.settings.fullscreenStartup!=="boolean")return;
  var input=document.getElementById("fullscreenStartup"),value=input.checked;
  fullscreenSaving=true;input.disabled=true;
  api("/api/settings",{fullscreenStartup:value},function(error){
    fullscreenStateAfter=stateRequestSequence;fullscreenSaving=false;input.disabled=false;
    input.checked=error?!value:value;
    state.settings.fullscreenStartup=input.checked;
    toast(error?error.message:value?"已开启全屏启动":"已关闭全屏启动，状态栏保持隐藏",!!error);refresh();
  });
}
function saveReverse() {
  var reverse = document.getElementById("reverse");
  api("/api/settings", { reverseKeys: reverse.checked }, function (error) {
    if (error) {
      reverse.checked = !reverse.checked;
      toast(error.message, true);
      return;
    }
    toast("设置已保存");
  });
}
function saveAutoStart() {
  var input = document.getElementById("autoStart");
  api("/api/settings", { autoStart: input.checked }, function (error) {
    if (error) {
      input.checked = !input.checked;
      toast(error.message, true);
      return;
    }
    toast(input.checked ? "已开启开机自启动" : "已关闭开机自启动");
  });
}
var backgroundSaving=false;
function saveBackgroundPlayback(){
  if(backgroundSaving||!state||!state.settings)return;
  var input=document.getElementById("backgroundPlayback"),value=input.checked;
  backgroundSaving=true;input.disabled=true;
  api("/api/settings",{backgroundPlayback:value},function(error){
    backgroundSaving=false;input.disabled=false;
    if(error){input.checked=!value;toast(error.message,true);refresh();return;}
    state.settings.backgroundPlayback=value;
    toast(value?"已开启后台播放":"已关闭后台播放");refresh();
  });
}
var playerEngineSaving = false;
function renderPlayerEngine() {
  renderVideoRenderMode();
  var select = document.getElementById("playerEngine");
  if (!playerEngineSaving) select.value = state.settings.playerEngine || "ijk";
  select.disabled = playerEngineSaving;
  var system = select.value === "system";
  var ids = ["decoder", "hardwareDecoder", "hdrMode", "rtspTransport"];
  for (var i = 0; i < ids.length; i++) document.getElementById(ids[i]).disabled = system || playerEngineSaving;
  document.getElementById("systemPlayerHint").style.display = system ? "" : "none";
}
function savePlayerEngine() {
  if (playerEngineSaving || !state || !state.settings) return;
  var select = document.getElementById("playerEngine"), value = select.value;
  playerEngineSaving = true;
  renderPlayerEngine();
  api("/api/settings", { playerEngine: value }, function (error) {
    playerEngineSaving = false;
    if (!error) state.settings.playerEngine = value;
    renderPlayerEngine();
    toast(error ? error.message : "播放器已保存，正在重新播放", !!error);
    refresh();
  });
}
function saveDecoder() {
  var decoder = document.getElementById("decoder"),
    hardware = document.getElementById("hardwareDecoder"),
    transport = document.getElementById("rtspTransport"),
    sps = document.getElementById("spsCompatibility");
  toast("正在切换解码配置…");
  api(
    "/api/settings",
    {
      decodeMode: decoder.value,
      hardwareDecoder: hardware.value,
      rtspTransport: transport.value,
      h264SpsCompatibility: sps.value === "true"
    },
    function (error) {
      if (error) {
        toast(error.message, true);
        refresh();
        return;
      }
      toast("解码配置已保存，正在重新播放");
    }
  );
}
function saveHdrMode() {
  var select = document.getElementById("hdrMode");
  select.disabled = true;
  api("/api/settings", { hdrMode: select.value }, function (error) {
    select.disabled = false;
    if (error) { toast(error.message, true); refresh(); return; }
    toast("HDR 模式已保存，正在重新播放");
    refresh();
  });
}
function renderHardwareDecoders() {
  var select = document.getElementById("hardwareDecoder"),
    selected = state.settings.hardwareDecoder || "auto",
    items = state.settings.hardwareDecoders || [];
  select.innerHTML = "";
  var automatic = document.createElement("option");
  automatic.value = "auto";
  automatic.textContent = "自动选择";
  select.appendChild(automatic);
  for (var i = 0; i < items.length; i++) {
    var option = document.createElement("option");
    option.value = items[i];
    option.textContent = items[i];
    select.appendChild(option);
  }
  select.value = selected;
  if (select.value !== selected) {
    var saved = document.createElement("option");
    saved.value = selected;
    saved.textContent = selected + "（当前）";
    select.appendChild(saved);
    select.value = selected;
  }
}
function renderPageState() {
  var s = state.settings;
  if(!fullscreenSaving){
    var fullscreen=document.getElementById("fullscreenStartup");
    fullscreen.disabled=typeof s.fullscreenStartup!=="boolean";
    if(!fullscreen.disabled&&stateRequestSequence>fullscreenStateAfter)fullscreen.checked=s.fullscreenStartup;
  }
  var proxy = document.getElementById("githubProxyUrl"), mode = document.getElementById("githubConnectionMode");
  if (!mode._dirty) mode.value = s.githubProxyEnabled === false ? "direct"
    : githubProxyChoice(s.githubProxyBaseUrl || "https://gh-proxy.org/");
  if (document.activeElement !== proxy && !proxy._dirty) {
    proxy.value = s.githubProxyBaseUrl || "https://gh-proxy.org/";
  }
  renderGithubProxyFields();
  document.getElementById("dnsMode").value = s.dnsMode || "system";
  document.getElementById("reverse").checked = s.reverseKeys === true;
  document.getElementById("autoStart").checked = s.autoStart === true;
  if(!backgroundSaving){document.getElementById("backgroundPlayback").checked=s.backgroundPlayback!==false;document.getElementById("backgroundPlayback").disabled=false;}
  document.getElementById("decoder").value = s.decodeMode || "auto";
  document.getElementById("hdrMode").value = s.hdrMode === "hardware_sdr" ? "mapping" : s.hdrMode === "passthrough" ? "hardware" : s.hdrMode || "hardware";
  document.getElementById("rtspTransport").value = s.rtspTransport || "tcp";
  if(!continuousTsSaving){
    var continuous=document.getElementById("continuousTsEnabled");continuous.disabled=typeof s.continuousTsEnabled!=="boolean";
    if(!continuous.disabled&&stateRequestSequence>continuousTsStateAfter)continuous.value=String(s.continuousTsEnabled);
  }
  document.getElementById("spsCompatibility").value = String(s.h264SpsCompatibility !== false);
  renderHardwareDecoders();
  renderPlayerEngine();
}
function saveDns(){var dns=document.getElementById('dnsMode');toast('正在切换 DNS…');api('/api/settings',{dnsMode:dns.value},function(error){if(error){toast(error.message,true);refresh();return}toast('DNS 配置已保存')})}
var githubProxySaving = false;
function githubProxyChoice(url) {
  var value = String(url).replace(/\/+$/, "") + "/";
  return /^(https:\/\/)(gh-proxy\.org|gh-proxy\.com|ghfile\.geekertao\.top|github-proxy\.memory-echoes\.cn|github\.tbap\.top)\/$/.test(value)
    ? value : "custom";
}
function renderGithubProxyFields() {
  var mode = document.getElementById("githubConnectionMode"), custom = mode.value === "custom";
  document.getElementById("githubProxyCustom").style.display = custom ? "" : "none";
  document.getElementById("githubProxyUrl").disabled = !custom || githubProxySaving;
  document.getElementById("githubProxySave").disabled = githubProxySaving;
  mode.disabled = githubProxySaving;
}
function changeGithubConnectionMode() {
  var mode = document.getElementById("githubConnectionMode");
  mode._dirty = true;
  renderGithubProxyFields();
  if (mode.value !== "custom") saveGithubProxy();
}
function saveGithubProxy() {
  if (githubProxySaving) return;
  var input = document.getElementById("githubProxyUrl");
  var value = input.value.replace(/^\s+|\s+$/g, ""),
    mode = document.getElementById("githubConnectionMode"), enabled = mode.value !== "direct",
    settings = { githubProxyEnabled: enabled };
  if (enabled) settings.githubProxyBaseUrl = mode.value === "custom" ? value : mode.value;
  githubProxySaving = true;
  renderGithubProxyFields();
  api("/api/settings", settings, function (error) {
    githubProxySaving = false;
    renderGithubProxyFields();
    if (error) {
      if (mode.value !== "custom") { mode._dirty = false; renderPageState(); }
      toast(error.message, true); return;
    }
    input._dirty = false;
    mode._dirty = false;
    state.settings.githubProxyEnabled = enabled;
    if (enabled) state.settings.githubProxyBaseUrl = settings.githubProxyBaseUrl || "https://gh-proxy.org/";
    renderPageState();
    toast(enabled ? "GitHub 加速已保存，新请求生效" : "已切换为 GitHub 直连，新请求生效");
    refresh();
  });
}
document.getElementById("githubProxyUrl").oninput = function () { this._dirty = true; };
startPage();

/* ---------- EasyTier ---------- */
var etForm = null;
var etPollTimer = null;
var etLogVisible = false;
var ET_STATE_TEXT = {idle: "未连接", connecting: "正在连接…", running: "已连接",
  error: "连接失败", unsupported: "不可用"};

function etEscape(value) {
  return String(value === undefined || value === null ? "" : value)
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function setEasyTierStatusText(text) {
  var node = document.getElementById("etStatus");
  if (node) node.textContent = text;
}

function describeEasyTier(data) {
  if (!data) return "未知状态";
  var text = ET_STATE_TEXT[data.state] || data.state;
  if (data.state === "running" && data.virtualIp) {
    text += "（" + data.virtualIp + " · 路由 " + (data.routeCount || 0) + " 条）";
  }
  if (data.message && data.message !== text) text += " · " + data.message;
  if (data.reason) text += " · " + data.reason;
  return text;
}

function renderEasyTierLog(data) {
  var node = document.getElementById("etLog");
  if (!node) return;
  var lines = data && data.log ? data.log : [];
  node.textContent = lines.length ? lines.join("\n") : "（暂无日志）";
  node.hidden = !etLogVisible;
}

function toggleEasyTierLog() {
  etLogVisible = !etLogVisible;
  var node = document.getElementById("etLog");
  if (node && etLogVisible) {
    node.hidden = false;
    node.scrollTop = node.scrollHeight;
  } else if (node) {
    node.hidden = true;
  }
}

function renderEasyTierNodes() {
  var list = document.getElementById("etNodeList");
  if (!list || !etForm) return;
  if (!etForm.nodes) etForm.nodes = [];
  var html = "";
  for (var i = 0; i < etForm.nodes.length; i++) {
    html += '<div class="et-node-row"><input type="text" data-et-node="' + i
      + '" value="' + etEscape(etForm.nodes[i])
      + '" autocomplete="off" spellcheck="false" placeholder="udp://主机:11010" />'
      + '<button type="button" onclick="removeEasyTierNode(' + i + ')">删除</button></div>';
  }
  list.innerHTML = html;
  var add = document.getElementById("etNodeAdd");
  if (add) {
    var full = etForm.nodes.length >= 3;
    add.disabled = full;
    add.style.display = full ? "none" : "";
  }
}

function renderEasyTierForm() {
  if (!etForm) return;
  var ip = document.getElementById("etIpv4");
  var prefix = document.getElementById("etPrefix");
  var name = document.getElementById("etNetworkName");
  var secret = document.getElementById("etNetworkSecret");
  var lan = document.getElementById("etLanCidr");
  if (ip && document.activeElement !== ip) ip.value = etForm.ipv4 || "";
  if (lan && document.activeElement !== lan) lan.value = etForm.lanCidr || "";
  renderEasyTierProxyState();
  if (prefix && document.activeElement !== prefix) prefix.value = etForm.prefix || 24;
  if (name) name.value = etForm.networkName || "";
  if (secret) secret.value = etForm.networkSecret || "";
  renderEasyTierNodes();
}

function updateEasyTierIpv4() {
  if (!etForm) etForm = {};
  var ip = document.getElementById("etIpv4");
  var prefix = document.getElementById("etPrefix");
  etForm.ipv4 = ip ? ip.value.trim() : "";
  etForm.prefix = prefix ? (parseInt(prefix.value, 10) || 24) : 24;
  setEasyTierStatusText((etForm.ipv4 ? "自定义地址 " + etForm.ipv4 : "自动分配（DHCP）")
    + " · 保存后自动连接");
}

function renderEasyTierProxyState() {
  var node = document.getElementById("etProxyState");
  if (!node) return;
  var cidr = etForm && etForm.lanCidr ? etForm.lanCidr : "";
  node.textContent = cidr
    ? "子网代理已启用：" + cidr + "（组网内其它设备可访问该网段下的设备）"
    : "子网代理未启用（本机网段留空时不开启该功能）";
}

function updateEasyTierLanCidr() {
  if (!etForm) etForm = {};
  var lan = document.getElementById("etLanCidr");
  etForm.lanCidr = normalizeEasyTierCidr(lan ? lan.value : "");
  renderEasyTierProxyState();
}

function normalizeEasyTierCidr(raw) {
  var value = (raw || "").trim();
  if (!value) return "";
  var prefix = 24;
  var slash = value.indexOf("/");
  if (slash > 0) {
    prefix = parseInt(value.substring(slash + 1), 10);
    value = value.substring(0, slash).trim();
    if (isNaN(prefix) || prefix < 1 || prefix > 32) return null;
  }
  var parts = value.split(".");
  if (parts.length !== 4) return null;
  var octets = [];
  for (var i = 0; i < 4; i++) {
    var n = parseInt(parts[i], 10);
    if (isNaN(n) || n < 0 || n > 255) return null;
    octets.push(n);
  }
  var address = ((octets[0] << 24) | (octets[1] << 16) | (octets[2] << 8) | octets[3]) >>> 0;
  var mask = prefix === 32 ? 0xFFFFFFFF : (0xFFFFFFFF << (32 - prefix)) >>> 0;
  var network = (address & mask) >>> 0;
  return [(network >>> 24) & 255, (network >>> 16) & 255, (network >>> 8) & 255, network & 255].join(".")
    + "/" + prefix;
}

function readEasyTierNodes() {
  var nodes = [];
  var inputs = document.querySelectorAll("[data-et-node]");
  for (var i = 0; i < inputs.length; i++) {
    var value = inputs[i].value.trim();
    if (value) nodes.push(value);
  }
  return nodes;
}

function addEasyTierNode() {
  if (!etForm) etForm = {nodes: []};
  if (!etForm.nodes) etForm.nodes = [];
  etForm.nodes = readEasyTierNodes();
  if (etForm.nodes.length >= 3) { toast("初始节点最多 3 个", true); return; }
  etForm.nodes.push("");
  renderEasyTierNodes();
  var inputs = document.querySelectorAll("[data-et-node]");
  if (inputs.length) inputs[inputs.length - 1].focus();
}

function removeEasyTierNode(index) {
  if (!etForm) return;
  etForm.nodes = readEasyTierNodes();
  etForm.nodes.splice(index, 1);
  renderEasyTierNodes();
}

function toggleEasyTierSecret() {
  var input = document.getElementById("etNetworkSecret");
  var eye = document.getElementById("etSecretEye");
  if (!input) return;
  var shown = input.type === "text";
  input.type = shown ? "password" : "text";
  if (eye) eye.textContent = shown ? "显示" : "隐藏";
}

function applyEasyTier(data) {
  if (!data) return;
  var section = document.getElementById("etSection");
  if (section) section.style.display = (data.available === false) ? "none" : "";
  etForm = data.config || etForm;
  renderEasyTierForm();
  setEasyTierStatusText(describeEasyTier(data));
  var save = document.getElementById("etSave");
  if (save) save.disabled = !data.supported;
  renderEasyTierLog(data);
  if (!data.supported && data.reason) setEasyTierStatusText(data.reason);
}

function loadEasyTier(after) {
  api("/api/easytier", null, function (error, data) {
    if (error) {
      setEasyTierStatusText(error.message);
    } else {
      applyEasyTier(data);
    }
    if (after) after(error, data);
  });
}

function pollEasyTier(times) {
  if (etPollTimer) clearTimeout(etPollTimer);
  var left = times || 15;
  function step() {
    loadEasyTier(function (error, data) {
      left -= 1;
      var running = data && (data.state === "running" || data.state === "connecting");
      if (left > 0 && running && (!data || data.state !== "running")) {
        etPollTimer = setTimeout(step, 1500);
      }
    });
  }
  etPollTimer = setTimeout(step, 800);
}

function saveEasyTier() {
  if (!etForm) return;
  var ip = document.getElementById("etIpv4");
  var prefix = document.getElementById("etPrefix");
  var name = document.getElementById("etNetworkName");
  var secret = document.getElementById("etNetworkSecret");
  var lan = document.getElementById("etLanCidr");
  var ipValue = ip ? ip.value.trim() : "";
  var lanValue = normalizeEasyTierCidr(lan ? lan.value : "");
  if (lanValue === null) {
    toast("本机网段格式不对，应像 192.168.2.0/24 这样；不需要代理就留空", true);
    return;
  }
  var payload = {
    action: "save",
    ipv4: ipValue,
    prefix: prefix ? (parseInt(prefix.value, 10) || 24) : 24,
    networkName: name ? name.value.trim() : "",
    networkSecret: secret ? secret.value : "",
    lanCidr: lanValue,
    nodes: readEasyTierNodes()
  };
  if (ipValue && ipValue.indexOf(".") < 0) {
    toast("虚拟 IPv4 地址格式不对，留空则由服务器分配", true);
    return;
  }
  if (!payload.networkName) {
    toast("请填写网络名称", true);
    return;
  }
  var save = document.getElementById("etSave");
  if (save) save.disabled = true;
  setEasyTierStatusText((ipValue ? "正在保存并连接（自定义 " + ipValue + "）"
    : "正在保存并连接（DHCP 自动分配）"));
  api("/api/easytier", payload, function (error, data) {
    if (save) save.disabled = false;
    if (error) {
      toast(error.message, true);
      setEasyTierStatusText(error.message);
      return;
    }
    etForm = data.config || etForm;
    renderEasyTierForm();
    renderEasyTierLog(data);
    toast(ipValue ? "已保存，使用自定义地址连接"
      : "已保存：先试 DHCP，20 秒内未分配会自动改用本机固定地址");
    pollEasyTier(30);
  }, 20000);
}

function disconnectEasyTier() {
  setEasyTierStatusText("正在断开…");
  api("/api/easytier", {action: "disconnect"}, function (error, data) {
    if (error) { toast(error.message, true); return; }
    applyEasyTier(data);
    toast("EasyTier 已断开");
  });
}

loadEasyTier();
