# 0.9.14beta1 本地正式版（2026-12-12）

用户要求：「我觉得可以打包一个正式版了，然后你总结一下和上次正式版比，多了哪些功能」；版本号由用户定为 `0.9.14beta1`。随后要求「安装到平板」。
状态：Release JVM 单元测试（`:app` 4,124 项、`:shared` 2,737 项，全部通过，失败／错误／跳过各 0）、R8、资源压缩、`lintVitalRelease`、APK 验签与 16 KiB 对齐均已通过；已通过 `adb -s 6el21u1000425 install -r` 覆盖安装到 MovinkPad Pro 14（`DTHA140` / Android 15，原 `0.9.9beta4` / code 105，首次安装时间 `2026-10-30 16:39:54` 保持不变，测试版 `com.xnotes.movinkpad.branchtest.master` code 28 未动）；未推送远端、未发布 GitHub Release。仪器测试未运行；平板上的 DOCX 离线批注、标签页／分屏交互与 PDF 擦除后前缓冲表现待真机确认。
本轮边界：本地打包正式版 APK 并覆盖安装到 MovinkPad Pro 14；不推送、不发布 GitHub Release。

## 源码与版本

- 源码 `86abea028f9aa77cae28d455c30832bf4dd16c93`：`com.xnotes.movinkpad`，`0.9.14beta1` / versionCode 106。
- 构建前清理了 `lintVitalRelease` 检出的 5 条上游合并残留的中文 `ExtraTranslation`（`material_single_tone`、`material_dual_tone`、`material_indigo`、`material_amber`、`material_rose`，`86abea02`）。
- 相对上一正式版 `0.9.9beta4`（`8ae3fe3b`，code 105）的主要新增与改进：
  - 同步上游 XNotes 0.9.12 与 0.9.13（98 个提交，排除液态玻璃与上游主题配色面板，保留黑白界面与本地存储／保存模型）。
  - 浏览器式顶部标签页与托盘（偏好设置开启，默认关闭）：等宽标签、一次点按关闭、原地切换与关闭、拖动分屏、长按菜单、托盘计时器／番茄钟／秒表／时间电量／隐藏工具栏。
  - 无限画布支持分屏（可与分页笔记、PDF 或另一张画布并排）；左右分屏合并为一条跟随当前焦点的完整工具栏，右上角 `×` 改为退出分屏；移除「保存分屏」（已有 `.xsplit` 照常打开）。
  - 画布工具栏默认顺序与分页栏对齐，分页与画布切换时工具栏按钮平滑滑动并伴随图标淡入淡出。
  - 离线导入 DOCX 为手写批注笔记（单份与批量导入，内置 Liberation Serif 与 Noto Serif CJK SC 缺失字体替代，原文件不变）。
  - 页码跳转整合进笔记设置面板子页，新增全局「绝对／正文」页码显示偏好并同步至设置面板、只读底栏、侧栏缩略图／目录／书签与搜索结果。
  - AI 接入 OpenAI Responses API（思考内容跨工具调用保留），输入框下方新增 Token 用量与缓存命中胶囊，回答被输出上限截断时给出明确提示。
  - 绘图与阅读增强：工具栏搜索入口、侧栏批注页、缩放比例与锁定提示、侧栏叠放不挤窄画布、点击页面右上角加书签、图形从中心画、荧光笔吸附图形与取色、虚线图形围合填色、截图复制到旁边、保持屏幕常亮、关闭滚动惯性、按数字排序文件名等。
  - 修复 PDF 和分页笔记擦除后续写误复用旧前缓冲笔迹的问题（待真机核实），以及关闭分屏文档回到首页时的根目录闪烁问题。

## 构建与核验

- 隔离工作树 `tmp/release-0.9.14beta1/source`，`--project-cache-dir <仓库根>/tmp/release-0.9.14beta1/gradle-arm64`，`JAVA_HOME=/opt/homebrew/opt/openjdk@21`，`--max-workers=4`（未跟踪的 `keystore.properties` 使用历史签名）；`:app:assembleRelease`、`:app:testReleaseUnitTest`、`:shared:testReleaseUnitTest`。
- APK：`build/xnotes/XNotes-0.9.14beta1-arm64.apk`，53,047,601 字节，SHA-256 `aafbcb861c09adcb6213e69b7864e51f12030abf5e1be494837d04b68275ee60`；包名 `com.xnotes.movinkpad`，`versionCode=106`，`versionName=0.9.14beta1`，非 `debuggable`、未设 `testOnly`，仅 `arm64-v8a`，签名证书 SHA-256 与 AGENTS.md 一致，16 KiB 对齐通过。
- 日志：[构建与测试](../build-logs/0.9.14beta1/build.txt)、[APK 核验](../build-logs/0.9.14beta1/verification.txt)、[SHA-256](../build-logs/0.9.14beta1/SHA256SUMS.txt)。
