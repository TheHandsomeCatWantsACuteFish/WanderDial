# 电脑上收听世界之声

<img src="windows.png" width="620" alt="世界之声 Windows 主窗口">
<img src="extension.png" width="230" alt="世界之声浏览器扩展弹窗">

从 [GitHub Releases](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/latest) 的 Assets 下载对应平台的文件。名称带有 Source code 的压缩包供开发者使用。

## 先听后加载

Windows、Linux 和 Chrome / Edge 扩展打开时先显示 100 个内置电台。此时可以收听、搜索和收藏，完整目录加载完成后会自动补全搜索结果。加载失败时，可点击「重试加载」，也可以在「设置与更新」中导入离线包。

## Windows 便携版

适用于 64 位 Windows 10 / 11，需 .NET Framework 4.8 和 [Microsoft Edge WebView2 运行时](https://developer.microsoft.com/microsoft-edge/webview2/)。完整解压到可写文件夹，保留同目录下的 DLL 和 ui 子目录。双击 WanderDial.exe 启动。此版没有 Windows 代码签名。可在 PowerShell 用 `Get-FileHash 文件路径` 比对发布页的 SHA256SUMS.txt。

点击最小化会隐藏到系统托盘。双击托盘图标可以恢复窗口，右键可以停止或退出。点击窗口关闭按钮会结束收听。收藏、偏好和更新目录保存在当前用户的 `%LOCALAPPDATA%\AirDial` 下。

## Linux 桌面版

适用于 x86-64 桌面。两种格式共用 Windows 版的播放器界面和内置电台目录，选择一种即可。以下命令在下载目录执行。

**DEB** 适用于 Ubuntu 22.04 及以上、Debian 12 及以上的 amd64 桌面。安装后在应用菜单中搜索「世界之声」或 WanderDial，也可在终端运行 `wanderdial`。

```sh
sudo apt install ./WanderDial-0.1.15-amd64.deb
```

**AppImage** 适用于允许非特权用户命名空间的桌面环境。无需安装 DEB。

```sh
chmod +x WanderDial-0.1.15-x86_64.AppImage
./WanderDial-0.1.15-x86_64.AppImage
```

如果提示缺少 FUSE，可运行 `./WanderDial-0.1.15-x86_64.AppImage --appimage-extract-and-run`。这只改变文件解压方式。若系统限制用户命名空间，请选 DEB 并保留系统的沙箱设置。

两种格式共用当前用户的配置。桌面提供托盘时可通过托盘菜单恢复窗口、停止播放或退出。没有托盘时，最小化会保留任务栏入口。直接关闭窗口会停止播放。

## Chrome 或 Edge 桌面版

建议使用最新的桌面浏览器，扩展使用 Manifest V3、后台音频页面和 Chrome 116 起提供的上下文查询接口。

1. 下载 [WanderDial-Chrome-Edge-0.1.15.zip](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-Chrome-Edge-0.1.15.zip)，解压到准备长期保留的文件夹。
2. 在 Chrome 地址栏打开 `chrome://extensions`，或在 Edge 地址栏打开 `edge://extensions`。
3. 启用「开发者模式」，点击「加载已解压的扩展程序」或「加载解压缩的扩展」，选中**直接包含 manifest.json 的文件夹**。
4. 在扩展菜单中固定「世界之声」。点击图标收听，关闭弹窗后可以继续播放。右上角的展开按钮可打开完整播放器。要停止播放，点播放器中的方形停止键。

详见 [Chrome 加载扩展说明](https://developer.chrome.com/docs/extensions/get-started/tutorial/hello-world#load-unpacked) 和 [Edge 加载扩展说明](https://learn.microsoft.com/microsoft-edge/extensions/getting-started/extension-sideloading)。开发者模式下更新程序时，将新版本解压到原文件夹并在扩展管理页面重新加载。移动文件夹或卸载扩展可能丢失个人记录。

扩展请求访问 HTTP 和 HTTPS 网站的权限，以连接不同域名下的电台、HLS 分片和 GitHub 或 jsDelivr 上的目录。扩展没有网页内容脚本，不读取网页内容或浏览历史。使用[离屏文档](https://developer.chrome.com/docs/extensions/reference/api/offscreen)播放，退出浏览器后会停止。部分工作或学校管理的浏览器可能不允许自行安装扩展。

## 界面语言

打开「设置与更新 / Settings」，顶部可以选择「跟随系统」「简体中文」或「English」。Windows 和 Linux 默认跟随系统界面语言，浏览器扩展跟随浏览器界面语言。英文环境下电台名称保留原文。设置会保存在本机，修改时不需要重新开始收听。同一浏览器配置中的弹窗和完整播放器会同步切换。

## 搜索和更新

用 Ctrl K 搜索，例如输入「英国 BBC」。选择中国后可继续按地区筛选。点击月亮可定时停止。加号支持手工添加直播地址及导入 UTF-8 编码的 M3U 列表。各终端独立保存个人数据。直播受地区、网络、编解码器和电台策略影响。

点播放器爱心右侧的双箭头（⇄）可直接选择线路，勾号标出当前源。开播或播放中连续 5 秒无响应，会自动尝试同一电台的下一个源。仅有一个源时，播放器重试一次。所有线路都失败后，点「重新连接」从主线路开始重试。有备用线路时也可点「选择播放源」。

多线路电台会显示线路编号，例如 `2/3` 表示正在用第 2 条线路，共有 3 条可选。下次点同一电台时，播放器优先尝试最近收听记录中播通过的线路。点双箭头仍可手动选择其他线路。

在播放器内按 `←` 或 `→` 切台，按 `空格` 播放或停止，按 `M` 静音或恢复音量，按 `Ctrl+K` 搜索。输入文字、操作下拉菜单或打开弹窗时，方向键不会切台。焦点在按钮上时，空格会按下该按钮。可在「设置与更新 → 键盘快捷键」中查看说明。

内置目录可离线浏览，直播需要联网。点击「设置与更新」可手动检查更新或关闭每日自动检查。与 Android 共用 catalog-v1 清单和压缩数据库。先校验文件大小、SHA-256、版本及电台数量，再写入本机缓存。更新失败时继续使用此前可用的目录。

可在「设置与更新」的「播放源更新」中选择自动切换、GitHub 直连或 jsDelivr 镜像。[下载最新离线包](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/catalog-v1/WanderDial-stations.airdial)。在扩展中，建议先点右上角展开完整播放器，避免关闭弹窗中断下载。用「导入离线包」打开可信来源的 `.airdial` 文件，无需登录或联网。

## 本地开发

播放时可以用系统媒体键切到上一台或下一台。Windows 和 Linux 桌面版按当前搜索结果切台，扩展按开始播放时的列表切台，关闭弹窗后仍可使用。具体按键取决于系统和浏览器。系统暂停保留定时，继续时会重新连接直播。播放器里的停止键会取消定时，⇄ 可以选择当前电台的其他线路。

当前窗口分别记住「发现电台」「我的收藏」「最近收听」「自建电台」的搜索词、地区、类型和浏览位置。再次点击当前栏目可以回到默认列表。更换国家或地区后，原来的省份会清空。按 `Ctrl+K` 或 `⌘K` 聚焦搜索框，按回车立即应用输入。清除筛选后若仍无结果，可再点「清空搜索」。

试着输入 `CNR3`、`BBCWorldService` 或 `FM1039`。目录记录了 103.9 的电台可以通过 `103.9 FM` 和 `ＦＭ１０３．９` 找到。切换到收藏或最近收听后，仍能使用这些电台的目录关键词。添加或导入自建电台后会重置自建栏的筛选，避免新台被原先的条件隐藏。

0.1.15 新增了自定义睡眠定时和短时断网恢复。测试方法、各端差异和预期结果见[播放器开发与回归测试](development.md)。

点自建电台行末的「⋯」可以改台名、改地址或移除该台。改名不打断播放。更换当前台的地址后需要重新点播放。移除时会先确认，再一起移除这台的收藏和历史。只想清理收听记录时，请用「设置与更新 → 清空最近收听」。这个操作会清除上次成功播放的线路，保留收藏和自建电台，也不会停止正在播放的音频。

更换电脑、浏览器配置或安装目录前，打开「设置与更新 → 收藏和自建电台 → 导出备份」。建议先将扩展展开为完整播放器，避免选择文件时关闭弹窗。在新设备上等完整目录加载后点「恢复备份」，核对数量后确认合并。备份文件是 `WanderDial-backup.json`。它包含自建台明文地址，不含历史，不能用作 `.airdial` 离线目录包。

如果扩展的后台音频页面被浏览器回收，打开的播放器会在发现中断时回到待播放状态。点播放可以继续收听。浏览器仍在尝试连接备用线路时，保留原来的超时和换源规则。

在 Windows x64 上安装 Node.js 24 和 .NET Framework 4.8，使用 PowerShell 在仓库根目录执行以下命令。

```powershell
npm ci --prefix clients
./clients/build.ps1
```

脚本会下载并校验固定版本的 WebView2 SDK，以系统 C# 编译器生成桌面程序，输出两个压缩包到 out 目录。只构建扩展可运行 `node clients/build.mjs`。如果替换内置目录，请同时更新 clients/ui/catalog.js 里的内置摘要及版本时间。

```powershell
./clients/node_modules/.bin/playwright.cmd install chromium
node clients/test-desktop.mjs
./clients/test-windows.ps1 -Live
node clients/test-streams.mjs
node clients/test-web-session.mjs
node clients/test-layout.mjs
node clients/test-search.mjs
node clients/test-media.mjs
node clients/test-listening.mjs
node clients/test-backup.mjs
node clients/test-offline.mjs
node clients/test-background.mjs
node clients/test.mjs
$env:TEST_CHANNEL = 'msedge'
node clients/test.mjs
```

布局测试覆盖中英文、小窗口、长电台名、定时器和带引号的 M3U 分组名。收听测试用本地音频验证备用线路、收藏回放、手动选源、定时输入和延时。后台测试连接本机模拟的 8 条无响应线路，检查重复点击、超时切换、停止和睡眠定时。

自建电台回归使用相同的测试命令。`test-listening.mjs` 会在两个窗口编辑同一台，模拟写入中途空间不足，并在首段音频返回前关闭弹窗。`test-offline.mjs` 检查历史上限和同地址的目录电台。`test-background.mjs` 检查离屏文档被回收后删除电台能否取消重试。

备份回归使用 `node clients/test-backup.mjs`。安装 WebView2 Runtime 后运行 `./clients/test-windows.ps1 -Backup`，在独立测试配置中验证原生 Windows 宿主能下载由本地界面生成的 JSON。该检查使用临时文件，跳过手动选择保存路径的对话框。

实播测试使用临时浏览器配置，通过 Chrome for Testing 和已安装的 Edge 联网检查 HLS、直接音频流、备用线路、更新校验及关闭页面后的播放。部分测试依赖实时网络和电台在线状态。Windows 版可在临时工作目录中使用 `WanderDial.exe --smoke-test`，会在独立配置中静音测试两种直播及更新，保存窗口截图和测试日志后退出。
