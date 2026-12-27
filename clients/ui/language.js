// Source strings are the Chinese UI. Only static controls and explicit labels are translated.
const webPlayer = document.documentElement.hasAttribute('data-pwa')
const english = Object.freeze({
  "安装应用": "Install app",
  "安装完成": "Installed",
  "添加到主屏幕": "Add to Home Screen",
  "在 iPhone 或 iPad 上，用 Safari 打开此页面，轻点「分享」→「添加到主屏幕」，开启「作为网页 App 打开」后轻点「添加」。": "On iPhone or iPad, open this page in Safari. Tap Share → Add to Home Screen, turn on Open as Web App, then tap Add.",
  "在 Chrome 或 Edge 中，打开浏览器菜单，选择「安装应用」或「添加到主屏幕」。": "In Chrome or Edge, open the browser menu and choose Install app or Add to Home screen.",
  "安装后可从主屏幕直接打开。已缓存的电台目录可离线搜索，收听直播需要联网。": "Open the player from your Home Screen. You can search a cached catalog offline. Live radio needs an internet connection.",
  "安装世界之声": "Install WanderDial",
  "当前离线，仍可浏览已缓存的电台。": "Offline. You can still browse cached stations.",
  "请联网后再收听直播。": "Connect to the internet to listen live.",
  "点击播放以继续": "Press play to continue",
  "已暂停": "Paused",
  "继续收听": "Resume",
  "完成": "Done",
  "网页版仅支持 HTTPS 播放源。部分电台会限制浏览器播放。": "The web player uses HTTPS streams only. Some stations restrict playback in browsers.",
  "请输入有效的 HTTPS 直播地址": "Enter a valid HTTPS stream URL",
  "精选 · 加载中…": "Loading more…",
  "精选电台可先听，正在加载完整目录…": "Listen to featured stations while the full catalog loads.",
  "完整目录加载失败，可继续听精选电台或更新目录。": "Couldn’t load the full catalog. Listen to featured stations or update the catalog.",
  "重试加载": "Retry loading",
  "正在搜索完整目录…": "Searching the full catalog…",
  "精选电台中没有匹配项，请重试加载完整目录。": "No featured stations match. Retry loading the full catalog.",
  "网页版仅支持 HTTPS 链接": "Only HTTPS links are supported on the web",
  "连接失败。电台可能暂时离线，或不支持浏览器播放。": "Could not connect. The station may be offline or may block playback in browsers.",
  "世界之声 · WanderDial": "WanderDial",
  "世界之声": "WanderDial",
  "发现电台": "Discover",
  "我的收藏": "Favorites",
  "最近收听": "Recent",
  "自建电台": "Custom",
  "添加电台": "Add station",
  "设置与更新": "Settings",
  "打开大窗口": "Open full player",
  "加载中…": "Loading…",
  "搜索电台、地区或类型": "Search stations",
  "搜索电台": "Search stations",
  "播放器": "Player",
  "准备收听": "Ready",
  "正在加载电台目录": "Loading station catalog",
  "上一个电台": "Previous station",
  "播放": "Play",
  "停止": "Stop",
  "下一个电台": "Next station",
  "随机收听": "Shuffle",
  "收藏": "Favorite",
  "选择播放源": "Choose a stream",
  "暂时无法收听": "Unable to play",
  "重新连接": "Try again",
  "已尝试全部 {n} 条线路，仍无法连接。\n请检查网络或稍后重试。": "None of the {n} streams connected.\nCheck your network or try again later.",
  "重试后仍无法连接这个电台。\n请检查网络或稍后重试。": "The stream is still unavailable after a retry.\nCheck your network or try again later.",
  "切换源": "Switch stream",
  "播放源": "Stream",
  "连续 5 秒没有播放进度时，自动切换到下一条线路。": "If playback stalls for 5 seconds, the player tries the next stream.",
  "这个电台只有一个播放源。点选可重新连接。": "This station has one stream. Select it to reconnect.",
  "睡眠定时": "Sleep timer",
  "静音": "Mute",
  "取消静音": "Unmute",
  "音量": "Volume",
  "地区": "Region",
  "全球": "Worldwide",
  "中国地区": "Region in China",
  "电台列表": "Station list",
  "关闭": "Close",
  "播放源更新": "Station updates",
  "更新线路": "Update source",
  "自动切换": "Automatic",
  "GitHub 直连": "GitHub direct",
  "jsDelivr 镜像": "jsDelivr mirror",
  "导入离线包": "Import offline file",
  "离线包": "Offline file",
  "正在校验离线包…": "Verifying offline file…",
  "离线包无效或版本过旧。已保留原目录。": "Invalid or outdated file. The current catalog is unchanged.",
  "自动模式优先使用 GitHub，失败后尝试 jsDelivr。只导入可信来源的 .airdial 文件。": "Automatic tries GitHub first, then jsDelivr. Only import .airdial files from a trusted source.",
  "每天自动检查一次": "Check automatically once a day",
  "立即更新": "Update now",
  "直播直连电台，收藏和收听记录保存在本机。": "Streams connect directly to broadcasters. Favorites and history stay on this device.",
  "电台名称": "Station name",
  "例如 我的音乐台": "e.g. My music station",
  "播放地址": "Stream URL",
  "也可导入 UTF-8 编码的 M3U 电台列表": "Or import a UTF-8 M3U playlist",
  "选择文件": "Choose file",
  "跟随系统": "System default",
  "界面语言 · Language": "Language · 界面语言",
  "正在连接": "Connecting",
  "正在换源": "Switching streams",
  "正在重连": "Reconnecting",
  "键盘快捷键": "Keyboard shortcuts",
  "上一台 / 下一台": "Previous / next station",
  "播放 / 停止": "Play / stop",
  "静音 / 恢复音量": "Mute / unmute",
  "空格": "Space",
  "正在直播": "Live",
  "连接失败，点击播放重试": "Failed to connect. Press play to retry.",
  "播放器连接失败，请重新打开世界之声": "Reopen WanderDial to reconnect to the player.",
  "列表中暂无电台": "No stations in this list",
  "切换收藏": "Toggle favorite",
  "选择线路或管理电台": "Choose a stream or manage this station",
  "没有找到电台，换个关键词或筛选条件试试": "No stations found. Try a different search or filter.",
  "正在加载目录…": "Loading catalog…",
  "点电台旁的爱心，即可添加收藏": "Tap the heart beside a station to save it here.",
  "收听过的电台会显示在这里": "Stations you listen to will appear here.",
  "点击「＋」添加自己的电台": "Tap + to add a station.",
  "从自建电台中移除": "Remove from custom stations",
  "编辑自建电台": "Edit custom station",
  "保存更改": "Save changes",
  "该地址已被其他自建电台使用。": "Another custom station already uses this URL.",
  "电台已在其他窗口变更，请重新打开。": "This station changed in another window. Reopen it to continue.",
  "播放地址已更新，点播放即可收听。": "Stream URL updated. Press Play to listen.",
  "同时从收藏和最近收听中移除该电台。": "This also removes the station from Favorites and History.",
  "确认移除": "Remove station",
  "取消": "Cancel",
  "清空最近收听": "Clear listening history",
  "清空本机的收听记录和上次播放的线路？收藏和自建电台会保留。": "Clear listening history and remembered streams on this device? Favorites and custom stations will be kept.",
  "确认清空": "Clear history",
  "已清空最近收听": "Listening history cleared",
  "后台播放已中断，点播放即可继续。": "Background playback stopped. Press Play to continue.",
  "收藏和自建电台": "Favorites and custom stations",
  "清除筛选": "Clear filters",
  "清空搜索": "Clear search",
  "导出备份": "Export backup",
  "恢复备份": "Restore backup",
  "备份不含收听记录。自建台地址以明文保存，可能含私人访问参数，请妥善保管。": "History is excluded. Custom stream URLs are saved in plain text and may contain private tokens. Keep the file safe.",
  "没有可备份的电台。": "There are no stations to back up.",
  "备份过大或包含无效数据，无法导出。": "The backup is too large or contains invalid data.",
  "请选择有效的世界之声备份文件（最大 4 MB）。": "Choose a valid WanderDial backup (up to 4 MB).",
  "请等待完整目录加载后再恢复。": "Wait for the full catalog to load before restoring.",
  "已有电台和收藏会保留。仅恢复可信来源的备份。": "Existing stations and favorites will be kept. Only restore backups you trust.",
  "收藏数量": "Favorites",
  "自建电台数量": "Custom stations",
  "新增收藏": "New favorites",
  "新增自建电台": "New custom stations",
  "跳过重复项": "Duplicates skipped",
  "无法匹配或不支持": "Unavailable or unsupported",
  "确认合并": "Merge stations",
  "列表已变更，请重新核对。": "The lists changed. Review the new counts.",
  "已合并到本机。": "Merged on this device.",
  "请先播放电台": "Play a station first",
  "取消定时": "Turn off timer",
  "等待网络恢复": "Waiting for network",
  "网络连接中断，请联网后重新播放。": "The connection was interrupted. Reconnect to the network and try again.",
  "睡眠定时 · 剩余 {n} 分钟": "Sleep timer · {n} min left",
  "再听 15 分钟": "Add 15 min",
  "自定义 1–240 分钟": "Custom: 1–240 min",
  "设定": "Set",
  "请输入 1 到 240 之间的整数": "Enter a whole number from 1 to 240",
  "仅支持 HTTP 和 HTTPS 直播地址": "Only HTTP and HTTPS streams are supported.",
  "无法保存到本机，请检查可用空间。": "Could not save changes. Check the available storage on this device.",
  "请检查名称和 HTTP(S) 直播地址": "Check the name and stream URL",
  "文件超过 1 MB": "File exceeds 1 MB",
  "无法读取文件，请重新选择": "Could not read the file. Select it again.",
  "HLS 直播请直接填写网址": "Enter the HLS stream URL directly",
  "每次最多导入 1,000 个电台": "Import up to 1,000 stations at a time",
  "没有找到可用地址": "No valid stream URLs found",
  "全部地区": "All regions",
  "尚未检查更新": "Not checked yet",
  "正在检查…": "Checking…",
  "已更新。": "Updated. ",
  "已是最新。": "Up to date. ",
  "更新失败，继续使用本机目录。": "Update failed. The local catalog is still available.",
  "目录加载失败": "Could not load catalog",
  "请完整解压安装包后重试。": "Extract the entire archive and try again.",
  "其他地区": "Other regions",
  "自建": "Custom",
  "文件过大": "File too large",
  "目录校验失败": "Catalog verification failed",
  "不支持此目录版本": "Unsupported catalog version",
  "电台数量不符": "Station count mismatch",
  "下载失败": "Download failed",
  "清单格式不正确": "Invalid manifest",
  "{n} 个电台": "{n} stations",
  "{n} 条线路": "{n} streams",
  "{n}分": "{n}m",
  "{n} 分钟后停止": "Stop after {n} min",
  "当前目录共 {n} 个电台": "{n} stations in this catalog",
  "上次检查于 {n}": "Last checked {n}",
  "全部": "All",
  "音乐": "Music",
  "新闻": "News",
  "交通": "Traffic",
  "谈话": "Talk",
  "爵士": "Jazz",
  "古典": "Classical",
  "体育": "Sports",
  "综合": "General",
  "自定义": "Custom",
  "音频": "Audio",
  "中央广播电视总台": "China Media Group",
  "北京": "Beijing",
  "上海": "Shanghai",
  "云南": "Yunnan",
  "内蒙古": "Inner Mongolia",
  "吉林": "Jilin",
  "四川": "Sichuan",
  "天津": "Tianjin",
  "宁夏": "Ningxia",
  "安徽": "Anhui",
  "山东": "Shandong",
  "山西": "Shanxi",
  "广东": "Guangdong",
  "广西": "Guangxi",
  "新疆": "Xinjiang",
  "江苏": "Jiangsu",
  "江西": "Jiangxi",
  "河北": "Hebei",
  "河南": "Henan",
  "浙江": "Zhejiang",
  "海南": "Hainan",
  "湖北": "Hubei",
  "湖南": "Hunan",
  "甘肃": "Gansu",
  "福建": "Fujian",
  "西藏": "Tibet",
  "贵州": "Guizhou",
  "辽宁": "Liaoning",
  "重庆": "Chongqing",
  "陕西": "Shaanxi",
  "青海": "Qinghai",
  "黑龙江": "Heilongjiang"
})
const pref = 'language'
let locale, englishUI
function systemLanguage() {
  const language = window.airDialSystem || window.chrome?.i18n?.getUILanguage?.() || navigator.language
  return /^zh(?:-|$)/i.test(language) ? 'zh' : 'en'
}
function tr(text, value) {
  const translated = englishUI && Object.hasOwn(english,text) ? english[text] : text
  if (value === undefined) return translated
  if (englishUI && text === '{n} 个电台' && value === 1) return '1 station'
  const label = typeof value === 'number' ? value.toLocaleString(locale) : value
  return translated.replace('{n}',label)
}

// Snapshot the supplied UI before the catalog or user data enters the DOM.
const staticLabels = []
const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
while (walker.nextNode()) {
  const node = walker.currentNode
  const key = node.data.trim()
  if (Object.hasOwn(english,key)) {
    const original = node.data
    staticLabels.push(() => { node.data = original.replace(key,tr(key)) })
  }
}
for (const el of document.querySelectorAll('[title],[placeholder],[aria-label]')) {
  for (const attr of ['title','placeholder','aria-label']) {
    const key = el.getAttribute(attr)
    if (key && Object.hasOwn(english,key)) staticLabels.push(() => {
      el.setAttribute(attr,tr(key))
      if (attr === 'title' && el.matches('button')) el.setAttribute('aria-label',tr(key))
    })
  }
}
function localize() {
  let mode = 'system'
  try { mode = localStorage.getItem(storagePrefix + pref) || mode } catch { /* Private browsing. */ }
  englishUI = (mode === 'system' ? systemLanguage() : mode) !== 'zh'
  locale = englishUI ? 'en' : 'zh-CN'
  document.documentElement.lang = locale
  document.title = tr('世界之声 · WanderDial')
  const picker = document.getElementById('language')
  if (!picker) return // The extension's audio document has no visible controls.
  picker.value = mode
  for (const update of staticLabels) update()
  if (window.chrome?.action) chrome.action.setTitle({title:document.title})
}
localize()
