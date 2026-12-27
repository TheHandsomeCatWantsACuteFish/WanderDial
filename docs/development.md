# 播放器开发与回归测试

[English](development.en.md) · [构建全部客户端](../README.md#构建与维护) · [目录维护](updates.md)

本文以 0.1.15 为基准，说明多端播放器的预期行为、构建方法和回归测试。

## 代码从哪里改

| 变化 | Android | Windows、Linux、扩展与 PWA |
| --- | --- | --- |
| 播放、换源、断网和定时 | [RadioService.java](../app/src/main/java/org/airdial/radio/RadioService.java) | [player.js](../clients/ui/player.js) |
| 选台、界面和定时菜单 | [MainActivity.java](../app/src/main/java/org/airdial/radio/MainActivity.java) | [app.js](../clients/ui/app.js)、[style.css](../clients/ui/style.css) |
| M3U 导入 | [Library.java](../app/src/main/java/org/airdial/radio/Library.java) | [app.js](../clients/ui/app.js) 中的 `playlistTitle` 和文件选择事件 |
| 自建电台、收藏和收听记录 | [Library.java](../app/src/main/java/org/airdial/radio/Library.java) | [library.js](../clients/ui/library.js) 读写本机记录，[app.js](../clients/ui/app.js) 处理编辑和多窗口刷新 |
| 搜索和切台 | [StationSearch.java](../app/src/main/java/org/airdial/radio/StationSearch.java)、[Catalog.java](../app/src/main/java/org/airdial/radio/Catalog.java)、[Station.java](../app/src/main/java/org/airdial/radio/Station.java) | [catalog.js](../clients/ui/catalog.js) 中的 `searchTerms` 和 `matchesSearch`，以及 [app.js](../clients/ui/app.js) 中的 `filter`、`step` |
| 收藏与自建台备份 | [Backup.java](../app/src/main/java/org/airdial/radio/Backup.java) | [backup.js](../clients/ui/backup.js) 与[跨端测试样本](../app/src/test/resources/backup-v1.json) |
| 中英文文案 | [英文资源](../app/src/main/res/values/strings.xml)、[中文资源](../app/src/main/res/values-zh/strings.xml) | [language.js](../clients/ui/language.js) |

扩展用 [worker.js](../clients/ui/worker.js) 串行转发指令，音频由离屏文档播放。弹窗关闭后不要依赖界面计时器。PWA 在页面内复用同一个音频元素，系统暂停和用户停止要分别处理。请修改源码，再重新生成 `out/` 和 `build/site/play/` 中的文件。

## 收听行为和验收标准

| 操作或条件 | 应观察到的结果 |
| --- | --- |
| 开播后一直收不到音频，第 4 秒再点同一行 | 原来的 5 秒计时继续。明确通过 ⇄ 指定线路可立即重新连接。 |
| 网络正常，连续 5 秒没有播放进度 | 尝试下条线路。单线路重试一次。明确的连接错误可提前切换。 |
| 已经播放过，随后断流且系统报告离线 | 从播放器发现断流起最多等 20 秒。此时不轮询备用地址。仅切换网络且音频仍在播放时，不中断收听。 |
| 等待期间恢复联网 | 优先重连原线路。目录已经撤下该地址时采用更新后的线路。等待超过 20 秒则提示检查网络，之后需要手动重试。 |
| 等待时停止、系统暂停、改听其他台或定时到点 | 旧电台不能因为联网事件、后台回调或页面重新可见而自行开播。 |
| 设 7 分钟，30 秒后点“再听 15 分钟” | 截止时间在原基础上加 15 分钟，即从第一次设定起共 22 分钟。切台不重算，取消定时不停止当前收听。 |

Android 在断流时检查默认网络，等待期间每秒复查。共享播放器使用 `navigator.onLine` 和 `online` 事件。能连接路由器但无法访问某个电台时，系统仍可能报告在线，此时走通常的换源流程。单个电台连接失败不能证明整台设备离线。

定时输入接受 1–240 的整数。剩余时间不超过 225 分钟时可再加 15 分钟。Android 以 `SystemClock.elapsedRealtime()` 为准，JS 使用绝对时间 `until`。后台任务可能被系统推迟，恢复执行时先核对截止时间。界面显示的分钟数向上取整，不能用显示值反算截止时间。

## 耳机、锁屏与系统媒体键

播放或连接时，系统的上一首和下一首按电台顺序循环。⇄ 仅更换当前台的线路。系统暂停保留电台、线路和睡眠截止时间，暂停期间的切台指令应被忽略。系统停止会取消定时。遇到断网、暂停或定时结束，请检查旧的目录查询、网络回调会不会意外重启播放。

| 客户端 | 如何确定下一台 |
| --- | --- |
| Android | `RadioService.RadioControls` 把 Media3 的跳转指令交给电台列表。前台使用 `MainActivity.step`。界面退到后台时，个人列表保留筛选后的顺序。「发现」按地区、类型和搜索词查询完整目录，可跨越未显示的分页。 |
| Windows、Linux、PWA | `player.js` 将系统指令交给 `app.js` 的 `step`，与界面切台共用最新搜索条件。PWA 遇到系统音频中断时忽略切台。桌面版继续收听会重新连接直播。 |
| Chrome / Edge | 弹窗开始播放时传递个人列表的有序标识或「发现」的筛选条件。离屏播放器按这个顺序切台，跳过已移除的个人电台。第一次在「发现」用媒体键时，`media-queue.js` 才读取本地目录，缓存匹配结果。关闭弹窗不会清空正在播放的列表。 |

扩展暂停较久后，浏览器可能回收离屏播放器。如果窗口仍保留暂停状态，点继续会先核对截止时间。整个会话被回收后，不能保证恢复原定时。系统提供哪些按钮、是否把耳机按键传给播放器，需在目标设备上确认。

运行 [test-media.mjs](../clients/test-media.mjs) 在离线扩展中模拟媒体键，覆盖备用线路、跨首尾、删除电台、快速连按和查找时暂停。桌面版由 `test-desktop.mjs` 验证系统暂停后从界面继续。Android 的 `RadioTest` 使用本机回环地址，不连接公共电台。

## 搜索、筛选与切台

输入先做 Unicode NFKC 规范化和小写转换。查询带拉丁字母的台名时，额外尝试忽略名称中的空格、连字符和句点。显示名称、电台标识和播放地址保持原样。频率搜索依赖目录已有的关键词和台名，不能推断未标注的频率。

| 回归操作 | 预期结果 |
| --- | --- |
| 分别查找 `CNR3`、`cnr 3`、`ＣＮＲ－３` 和 `BBCWorldService` | 前三项可以找到 CNR-3 音乐之声，最后一项可以找到 BBC World Service。 |
| 收藏北京交通广播，再分别搜索 `FM1039`、`ＦＭ１０３．９`、`103.9 FM`、`103.9MHz` | 完整内置目录加载后，发现、收藏和最近收听中已有的该台均能匹配。单独输入的纯数字保留字面含义。 |
| 输入新关键词后立刻按下一台或随机听 | 先应用新搜索。没有匹配项时保持当前播放，不能误播上次搜索的结果。随机听有多个候选时排除当前台。 |
| 切换栏目后返回 | 保留列表首个可见台及偏移量。Android 退出搜索后回到原列表。共享界面在本窗口中分别保留每栏的搜索与筛选，再次点击当前栏目可重置。 |
| 选中类型和地区后搜索无匹配的台 | 「清除筛选」只清除地区、下属地区和类型。若关键词仍无匹配，再提供「清空搜索」。 |

Android 从 SQLite 同时读取台名和 `keywords`，重新打开时由目录匹配补全收藏及历史的关键词。共享播放器按电台 ID 查询当前目录。关键词不写入个人备份。没有目录匹配时仍可按保存的台名等字段查找。Android 在单独的后台线程上执行目录检索，旧查询和切台回调都要检查是否过期。输入等待时间为 Android 220 毫秒，其他客户端 120 毫秒。按搜索键、回车或切台时立即刷新，避免使用上一次的候选列表。

运行 [test-search.mjs](../clients/test-search.mjs) 检查扩展离线搜索、重新定位、筛选重置与连续操作。Android 由 `RadioTest` 覆盖目录、收藏、随机听及搜索返回。PWA 用 `test-pwa.mjs` 在 Chromium 和 WebKit 验证同一组频率与台名。

## 自建电台和收听记录

Android 长按电台，其他版本点电台行末的「⋯」，选择「编辑自建电台」。自建台以第一条播放地址标识，目录台用地区代码和台名标识。两者可以共用地址。编辑和删除只影响选中的自建台。

| 复查操作 | 应观察到的结果 |
| --- | --- |
| 收藏自建台并播放，再改名或导入同地址的新台名 | 播放不中断，收藏、最近收听、播放器标题同步更新。保留备用地址和上次播通的线路。 |
| 把地址改成另一自建台的地址，或在第二个窗口提交过期表单 | 提示冲突，不覆盖已保存的台。改为新地址后，旧连接和定时结束，点播放才连接新地址。 |
| 删除当前自建台 | 先确认。确认后停止该台及后台重试，移除对应的收藏和历史。同地址的目录台不受影响。 |
| 开播前关掉扩展弹窗，播通后停止，再打开 | 最近收听有这条记录。连接失败或中途取消的其他台不能覆盖上次成功收听的台。 |
| 播放中清空历史，再打开扩展弹窗 | 仍在收听，历史保持为空，收藏和自建台保留。下次主动开播后重新记录。 |

Android 使用同一次 `SharedPreferences.Editor.apply()` 保存关联列表，最多保留 80 条历史。共享播放器最多保留 100 条。扩展由 [audio.html](../clients/ui/audio.html) 加载 `library.js`，在音频元素触发 `playing` 时写入 `recent` 和 `last`。界面只读取记录，避免重开弹窗时重复写入。PWA 使用 `wanderdial:` 前缀。清空历史也会清除已记住的线路。

`localStorage` 不支持多键事务。`saveLibrary` 在写入失败后按相反顺序尝试恢复本次已写入、且仍未被其他窗口修改的值。存储权限突然被撤销或多个窗口同时写入时，无法保证全部恢复。请勿把这个机制当作跨设备同步。

回归时运行下方的 `test-listening.mjs` 检查两窗口编辑、空间不足、弹窗关闭和清空记录，运行 `test-offline.mjs` 检查历史淘汰和同地址电台。用 `test-background.mjs` 验证离屏文档被浏览器回收后，删除电台仍能取消后台重试。

## 备份与恢复

Android 入口在「＋ → 备份与恢复」，其他版本在「设置与更新 → 收藏和自建电台」。备份文件 `WanderDial-backup.json` 使用 UTF-8，最多 4 MiB。自建台和收藏各最多 5,000 项，每台最多 128 条线路。导出和恢复都在本机进行，不上传个人列表。备份会保留自建台完整网址，其中可能带访问参数，切勿把真实用户的备份提交到仓库。

```json
{
  "format": "WanderDial",
  "version": 1,
  "custom": [{"name": "My FM", "urls": ["https://example.org/live"]}],
  "favorites": [{"code": "CN", "name": "北京交通广播"}, {"custom": 0}]
}
```

- 目录收藏只保存地区代码和台名。恢复时用完整本地目录查找，并处理已知改名。没有匹配项就跳过，禁止从备份给目录台注入播放地址。
- 自建收藏用从零开始的数组下标引用 `custom`。第一条可用地址相同的自建台保留本机条目。PWA 只保留 HTTPS 线路，没有可用线路的台及其收藏分别计入跳过数量。
- 恢复前先检查格式、版本、数量、索引和地址，再显示预计新增、重复、不可用的数量。确认后追加新条目，原有顺序不变。其他窗口改变列表导致数量变化时，重新显示预览。恢复不自动开播，也不改变最近收听、音量、语言或定时。收听记录和上次使用的线路不会导出。
- Android 通过系统文件选择器读写。Windows 和 Linux 限制下载来源，只为内置页面生成的 JSON 备份开放保存入口。测试要区分页面生成文件、宿主允许下载、用户最终选定路径这三个环节。

## 扩展后台失联复查

在扩展完整窗口播放本地测试音频。开始播放后关闭离屏音频文档，保持窗口可见。前台每 5 秒检查一次已播通的音频文档是否还存在。预期界面提示中断、取消剩余定时显示、保留选台，不自动播放。点击播放后可重新收听。切回隐藏的窗口时也会重新读取播放器状态。仍在连接时由后台工作线程按原截止时间处理换源。

使用 `test-listening.mjs` 验证上述流程。静音浏览器可能回收音频文档。测试将不同场景拆开，单独验证重新创建、清空记录时持续播放和关闭弹窗后才播通。长时间后台播放仍需真实设备复查。

## 本地回归

在仓库根目录使用 JDK 17、Android SDK 36、Node.js 24 和 PowerShell 7。依赖已安装时可跳过安装命令。测试使用临时浏览器配置，音频来自本机测试服务器或模拟播放器。

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleRelease
npm ci --prefix clients --ignore-scripts
./clients/node_modules/.bin/playwright.cmd install chromium webkit
node clients/test-streams.mjs
node clients/test-web-session.mjs
node --test clients/linux/test.cjs
node clients/build.mjs
node clients/test-desktop.mjs
node clients/test-layout.mjs
node clients/test-search.mjs
node clients/test-media.mjs
node clients/test-listening.mjs
node clients/test-backup.mjs
node clients/test-offline.mjs
node clients/test-background.mjs
```

- Android 测试报告在 `app/build/reports/tests/testDebugUnitTest/index.html`。断网测试用本机无响应连接模拟卡顿，并标记这条线路曾经播通。
- 备份测试用同一份 JSON 对照 Android、扩展和 PWA 的合并结果。扩展还会验证下载、取消、重复恢复、并发编辑，以及错误文件不会改写用户列表。在 Windows 上构建便携包后用 `./clients/test-windows.ps1 -Backup` 检查 WebView2 实际导出。手动复查时再验证取消保存和覆盖提示。
- 两项 JS 时钟测试可单独运行。排查锁屏唤醒后误播放时，先查 `test-web-session.mjs`。后台测试依次等待 8 条无响应线路，运行约一分钟。
- 已安装 Edge 时，可在同一终端设置 `$env:TEST_CHANNEL = 'msedge'` 后重跑布局、收听和后台测试。结束后运行 `Remove-Item Env:TEST_CHANNEL`。
- PWA 测试同时访问中英文首页。准备好 GitHub Release 的 API 响应 JSON 和包含五个安装包、`SHA256SUMS.txt` 的目录后，运行下面的命令。官网构建会校验这些文件。若已生成两种语言的首页且未修改官网，只需重跑最后两行。

```powershell
python -m unittest discover -s website
python website/build.py build/release.json build/packages
node clients/build-pwa.mjs
node clients/test-pwa.mjs
```

## 手工复查

在有三台的筛选结果中播放第二台，设置 7 分钟定时。锁屏后用耳机切到第三台，再按下一首应回到第一台。按系统暂停，检查切台不会发声。从界面继续后确认定时仍在原截止时间结束。扩展要另测关闭弹窗，Android 要另测搜索后立即锁屏，iPhone 要另测来电打断。

用 UTF-8 保存下面的 M3U，导入后应显示完整台名 `Radio, FM`。示例网址仅供解析测试。带 `#EXT-X-` 的 HLS 播放清单应提示直接填写直播网址。

```m3u
#EXTM3U
#EXTINF:-1 group-title="Jazz, Blues",Radio, FM
https://example.org/live
```

发布前请在 Android 真机和 iPhone 主屏幕 PWA 上测试切换 Wi-Fi 与蜂窝网络、来电、拔下耳机、锁屏到定时结束，以及恢复网络后是否保持停止。记录设备、系统、语言、原线路序号和触发动作。报告问题时请移除私人地址和网址中的访问凭据。
