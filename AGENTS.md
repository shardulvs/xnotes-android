# XNotes for MovinkPad：协作约定

本文件只记录**当前有效**的长期规则。一次性授权（某次打包、推送、合并）及其历史记录在 [`docs/movinkpad/authorization-history.md`](docs/movinkpad/authorization-history.md)，过期后不再约束后续工作。新规则写入对应主题，替换旧条目而非在末尾追加。

## 开始工作

- 先读 `MOVINKPAD.md`、`README.md`、`docs/movinkpad/project-brief.md`，并检查 `git status`。
- 本仓库自成一体，外层工作区的诊断工具不是本仓库的模块。外层工作区与本仓库各自维护说明；原型功能以本仓库为准。
- 目标设备：Wacom MovinkPad Pro 14、Android 15、Pro Pen 3。产品参照：OneNote Android 平板版（不改为 Windows 桌面版）。
- 保留上游许可证与第三方声明。
- 需要 Python 环境时用 `uv` 创建。临时文件放在已忽略的 `tmp/`，不放进源码或正式文档。

## 工具链与构建

- JDK 21、Gradle Wrapper 8.13、AGP 8.12.3、SDK / Build Tools 36 / 36.0.0、NDK 27.0.12077973、CMake 3.22.1。不要引入诊断工具的 AGP 8.12.0。
- 允许在本机直接编译，遵守执行环境权限。
- 交付限定 ARM64；不使用 `android.injected.build.abi` 等 IDE 注入参数，避免生成 testOnly APK。
- Release 构建的 `buildDirectory` 放到 iCloud 同步目录之外，避免出现 `… 2.*` 重复文件（见 Release 记录）。
- 分支测试使用独立工作树和构建目录。ARM64 交付与 x86_64 模拟器构建除输出目录外，还需用 `--project-cache-dir` 隔离 Gradle 项目状态，避免切换构建目录后 DEX 增量缓存残留旧路径。

### iPadOS（`ipados` 分支）

- 结构：`:shared`（KMP，Android + iosArm64 + iosSimulatorArm64）放 `core/`、`format/`、`storage/`、`map/` 的纯逻辑与便携 IO `com.xnotes.kio`；`:nativelibs` 为 iOS 的 PDFium 与 tree-sitter；`:iosKit` 导出 `XNotesKit` 框架并独占 Compose Multiplatform；`iosApp/` 是 Xcode 工程，Swift 只做入口。平台代码用 Kotlin/Native 写在 `iosMain`。不得在 `:app` 或 `:shared` 的 Android 目标引入 Compose Multiplatform 或升级 Android 依赖。
- 本机默认 `java` 为 25，Gradle 必须用 `JAVA_HOME=/opt/homebrew/opt/openjdk@21`。iOS 测试不走 standalone 模式，需先打开 iPadOS 18+ 模拟器，再以 `-PiosTestDevice=<UDID>` 运行 `:shared:iosSimulatorArm64Test`。
- 两端笔记文件完全互通：改动编解码须通过 `shared/src/commonTest/fixtures/interop/` 金样在 JVM 与 iOS 上的测试；金样由迁移前的 Android 编解码器生成，不得用新代码重新生成。
- 安装身份：应用名 XNotes，Bundle ID `com.xnotes.ipad`，仅 iPad，最低 iPadOS 18；笔记在「文稿」目录（「文件」App 可见），私有资料在 `Library/`。免费 Apple ID 签名，不提交签名团队；真机安装与 Android 一样需用户每次明确要求。
- 模拟器结果不代表 iPad GPU、Apple Pencil 手感与延迟；这些在 iPad Air（M2 及以后）+ Apple Pencil Pro 上单独验收。

## Git、打包与发布

- 保留用户已有修改。功能阶段或修复完成并通过相关验证后，自动本地提交与本次任务相关的改动，无需再问；不夹带无关修改。
- 推送、新建远端分支、改 Git 配置、打包 APK、设备安装、GitHub Release 均需用户**每次**明确要求；某次授权只对该次有效，不顺延到后续任务。授权与合并的历史记入 `docs/movinkpad/authorization-history.md`，不写入本文件。
- 发布说明（GitHub Release 说明、版本记录中的面向用户文字）交由 Gemini 系列模型撰写，主代理提供改动范围与验证结果并核对事实；Gemini 系列模型不可用时由主代理直接撰写。提交信息由主代理直接撰写。
- 合并开发分支后保留原分支，除非用户要求删除。
- 版本只用版本号称呼，如 `0.9.8`、`0.9.9beta`：GitHub Release 的标题、标签（`v<版本号>`）、说明、APK 文件名（`XNotes-<版本号>-arm64.apk`，不含设备名）及面向用户的文档都不写「Release N」或 versionCode 序号。应用的 versionName 与发布版本号一致；versionCode 只作覆盖升级用的内部递增值，在核验记录中列出即可。

### 安装身份

| 构建 | 包名 | Gradle 参数 |
| --- | --- | --- |
| 正式版 | `com.xnotes.movinkpad` | 无 |
| 旧双窗格测试版（不再维护） | `com.xnotes.movinkpad.splitpreview` | `-PsplitPreview=true` |
| 旧 AI 测试版（不再维护） | `com.xnotes.movinkpad.aipreview` | `-PaiPreview=true` |
| 主分支测试版 | `com.xnotes.movinkpad.branchtest.master` | 初始化脚本，`-PbranchTestId=master` |
| 图层测试版 | `com.xnotes.movinkpad.branchtest.layers` | 初始化脚本，`-PbranchTestId=layers` |
| 按键录入测试版 | `com.xnotes.movinkpad.branchtest.penshortcuts` | 初始化脚本，`-PbranchTestId=penshortcuts` |
| 导图 v2 测试版 | `com.xnotes.movinkpad.branchtest.mindmapv2` | 初始化脚本，`-PbranchTestId=mindmapv2` |
| Zotero 测试版 | `com.xnotes.movinkpad.branchtest.zotero` | 初始化脚本，`-PbranchTestId=zotero` |

各测试版与正式版独立安装，互不覆盖。分支测试包使用 `scripts/branch-preview.init.gradle`；后续更新沿用各自包名与签名，递增 `branchTestVersion`，交付时报告包名和源码提交。旧 AI / 双窗格专用测试包不再纳入本地打包。不同功能分支未经用户要求不相互合并。

### 签名与覆盖升级

- 覆盖升级必须沿用已交付 APK 的签名，并提高对应包的 versionCode；交付前核对签名证书与安装身份。不要重新生成密钥，不要求用户卸载旧版。
- 原签名密钥通过已忽略的 `keystore.properties` 配置，Debug 与 Release 共用；不提交密钥或密码，不覆盖服务器默认调试密钥。证书 SHA-256：`A0:45:3B:7B:E6:C0:C8:23:9E:86:16:20:86:12:C4:12:CF:50:1D:A8:89:8C:7A:04:50:CC:92:3C:8E:35:84:51`。
- `-PmovinkpadPreviewSigning=true` 让 Release 使用 Debug 签名配置（沿用历史本机签名）。
- Release 启用 R8 与资源压缩，关闭 debuggable。
- 发布说明必须保留尚待真机确认的边界，不把候选修复写成已解决。

## 验证

- 运行相关单元测试与 Android 事件测试。模拟器或 JVM 结果不代表目标设备兼容；硬件验收单独记录设备、系统版本、笔型号和结果。
- 平台行为不同的回归（如 Android `org.json` 与 JVM 测试依赖对 `JSONObject.NULL` 的处理差异）需保留仪器测试，不能用 JVM 结果替代。
- 文件实体身份与内容版本分开验证；不得把 `creationTime` 当跨平台稳定身份（Android 可能回退为 mtime）。存储发布须保留 Android 实际文件系统测试，覆盖自身创建／写入／替换及失败清理；Robolectric 的 SDK 配置不能证明主机 NIO 与 Android 行为相同。
- 涉及前缓冲、Surface 重挂或 GPU 的显示修复，区分源码验证与目标 GPU 真机验证。
- 未运行的验证明确标记，不宣称通过。

## 笔输入

- Pro Pen 3 实测原始位保持 `0x20`、`0x40`、`0x04`，保留原始位掩码与轴值，不改写原始事件。
- 从触摸与悬停的 buttonState 检测边沿：比较 MOVE / HOVER_MOVE 上的状态变化，并对独立按钮事件去重。区分手写笔、手指与取消事件。不硬编码 deviceId。
- `pen/ProPenButtons` 是纯状态机，运行时接收映射槽位；`pen/ProPenInput` 为两种编辑器表面适配 Android 事件。
- 保留被取消的笔画与工具设置；笔画中途不切换工具。
- 选择移动／缩放／旋转等未确认预览在取消、第二指接管或清选区前恢复原几何、连接绑定与索引，不产生内容历史。成功操作先完成命令再通知宿主，避免自动切工具误回滚已确认内容；指针 IDLE 不等于保存捕获已稳定。

### 通用按键录入

- 以实际 MotionEvent / KeyEvent 信号录入并绑定工具或操作。旧 `pro_pen_bindings` 不迁移、不读取；新 `pen_shortcuts` 从空列表开始。
- 上游的侧键按住、第二侧键、按键点按与笔双击设置不提供界面、不写回设置（`SettingsTest.retiredStylusTapSettingsAreIgnoredOnLoad` 检查）。
- 持久化使用设备描述符与事件身份，不持久化临时 deviceId。录入仅在设置页显式启动，不添加全局无障碍监听。
- 录入时每种事件类型最多接受一个候选，禁止把多个实体键静默合并。
- 笔画中的按钮转换仅在正常抬笔后提交；取消整笔丢弃全部转换，取消某键只丢弃该次按压。
- 所有窗格交接（标题、触摸、悬停、关闭）传递带输入身份与有效 HOLD 顺序的快照；继承的 SELECT、已被手动选工具覆盖的 HOLD 不得重触发。View 重挂与窗口失焦分开处理。
- HOLD 只改变实际输入工具；工具栏高亮使用独立的正式选择状态，SELECT 与手动选工具才更新正式选择。分页栏、画布栏和分屏那一条栏遵循同一规则，不得为稳定工具栏而取消临时功能或在笔画中切换工具。

## 界面

- 仅黑白：纸面、面板、菜单为纯白 #FFFFFF / 纯黑 #000000，夜间反转，普通控件选中态完全反转；思维导图节点选中保留节点底色与内容颜色，以外圈轮廓标示，单选/多选一致，不整块反色。允许中性灰阶（R = G = B）表现层级（次要文字、分隔线、填充、背景）；不用彩色强调色、渐变、半透明玻璃或装饰阴影（界面阴影由 `ChromeTokensTest` 检查）。笔迹颜色与 PDF 属于内容，不受主题约束。
- 页面上的工具标记（选框、套索、手柄、光标、参考线、文本框边框）须与页面形成对比，而非跟随主题：读取 `CanvasState.palette` / `TextEditHost.overlayPalette`，夜间模式下在 PDF 或浅色页面上改用黑色。无限画布同一视图混有黑纸与白图片，因此 `OverlayTessellator` 在每个标记下垫 1 px 反色描边；其深色取 (1, 1, 1)，因为夜间笔迹会把精确的 (0, 0, 0) 重绘为白色。
- 界面字号与间距只取自 `ui/theme/Tokens.kt`（`TextSize`、`Space`），由 `ChromeTokensTest` 检查；控件触控区不小于 48 dp（`MinTouchTarget`）。详见 `docs/movinkpad/ui/ui-monochrome-tokens-2026-11-03.md`。Release 98 已在 MovinkPad Pro 14 / Android 15 通过日夜间真机视觉验收，见 `docs/movinkpad/releases/device-acceptance-release98-2026-11-08.md`。
- 用户可见文字放入字符串资源：英文在 `values/`，相同的简体中文在 `values-b+zh+Hans/` 与 `values-zh-rCN/`。AI 界面文字在 `ai.xml`；`ai/` 后端消息经 `AiText.t(AiMsg…)` 与 `ai_messages.xml`；`storage/` 消息经 `StorageText.t(StorageMsg…)` 与 `storage_messages.xml`。持久化键（AI 轮次状态、默认会话标题）与面向模型的提示词保持不变，仅在显示时翻译。
- 功能名称统一为「AI」，截图入口、浮窗和设置不再使用「问 AI」。

### 工具栏

- 新增按钮在 `core/tools/ToolbarLayout.kt` 的 `NOTE_ITEMS` / `CANVAS_ITEMS` 中声明属于分页栏还是画布栏，旧布局缺的按钮按 `INSERT_AFTER` 或 `OWN_SECTION` 补入；改动由 `ToolbarLayoutTest`、`MapToolbarTest` 检查。
- 画布栏与分页栏默认排列一致：画布的图层按钮占分页栏侧栏按钮的位置，各自独有的按钮放在同类旁边；由 `ToolbarLayoutTest.canvasMatchesNoteOrder` 检查。
- 左右分屏只有一条工具栏：显示最后点过那一侧文档的完整工具栏（含设置面板），沿窗口顶部或底部铺满；上下分屏、或一侧在文件列表时，各窗格各有一条完整工具栏。分屏的换方向、左右互换和退出分屏放在栏末尾；退出分屏留下这一侧铺满窗口，另一侧放下文件（开着标签页时它的标签保留）。
- 标签栏显示时，工具栏不再显示文件名。

## 文档打开与分屏

- 画布可以进入分屏（与笔记或另一张画布）：含画布的两份文件经 `openPairOneByOne` 依次打开到两个窗格，两份笔记仍走原生分屏打开。冷启动时含画布的分屏只恢复主窗格自身。
- 主菜单打开普通文档进入单文档模式；窗格首页只替换该窗格。仅显式打开或恢复分屏才进入双窗格；关闭文档先回该窗格首页，再关闭首页才移除窗格。
- 标签页（偏好设置开启，默认关）只记文件名和位置，不持有文档：标签跟随窗格实际显示的文件（`OpenTabs.sync`），切换、分屏、关闭标签都经 `OpenTabs.Host` 走已有的保存、询问与关闭流程。关闭显示中的标签：单屏时原地打开相邻标签，最后一个才回主页；分屏时直接退出分屏，另一侧铺满。显示中的标签等窗格真正放下文件后才从标签栏移除，取消保存询问则保留。标签等宽，标题过长以省略号结尾。
- 不提供「保存分屏」；已有的 `.xsplit` 分屏文件照常打开。
- 替换前等待待替换窗格已接受的保存和输入事务；打开失败或取消保留原工作区，旧回调不得修改新模型。不得为打开文件强制提交或取消笔画、选择或样式预览。
- 更换模型只丢弃旧草稿、预览和异步请求，不把旧手势补交到新模型；旧事务由原拥有者收尾。
- 文件树仅为已确认存在子文件夹的节点显示展开箭头；共享文档关闭拥有者时保留另一侧首页的位置。文件新建、重命名、移动、删除经 `Editor.notifyTreeChanged()` 通知工作区全部窗格重新列出。
- 按窗格创建的对象（`Editor` 及其副窗格）不得在永不取消的作用域里启动常驻收集器；观察共享状态用 Compose `collectAsState` 或直接读取 `StateFlow.value`，否则释放的副窗格和重建的 Activity 会被协程一直持有。
- 分页和画布跨宿主重挂分别使用 `Editor.surfacesForAttach()`、`InfiniteEditor.surfacesForAttach()`：先归还暂存笔迹、断开旧回调并完成旧绘制器脱离，再替换绘制表面；保留文档、视口、撤销和用户前缓冲设置。不得以工具栏稳定代替重挂保护。见 `docs/movinkpad/rendering/split-wet-ink-2026-11-04.md`、`docs/movinkpad/rendering/canvas-split-black-2026-11-07.md`；显示及 GPU 结论须真机验证。

- 新画布首帧上屏前保留菜单并隔离输入，保持宿主结构稳定；首次绘制与旧窗口回调不能错认新一代打开。见 `docs/movinkpad/rendering/canvas-open-flash-2026-11-08.md`。

## 存储、PDF 与迁移

- 笔记本地离线保存，无账号、同步或应用后端；修改须持久化，存储、导入、删除和迁移须验证失败与恢复路径。
- 直接流式打开与快速保存：打开 `.xnote` 与 `.xcanvas` 只做一次中央目录元数据检查（`ZipTail`）和单遍流式解码，不复制整包临时快照、不做全条目双遍解压或重复容器 SHA-256。分页笔记前序 `STORED` 资源不变且超过阈值时优先经 `ZipTail.splice` 原地替换末尾 `manifest.json`（含外置 PDF 笔记的插图／录音）；其余情况先完整编码到私有临时文件再单次落盘（自有目录原子 `move`，外部 SAF 描述符单次流式写出并 `sync`），不保留双备份迁移日志。见 `docs/movinkpad/storage/direct-storage-2026-11-26.md`。
- 会话与冷启动恢复（`LastPresentation` + `SessionStore` / `CanvasSessionStore`）：编辑、停笔、自动保存、返回首页与切换文档均不写会话正文副本。应用进入后台（`onPause`）时在自动保存完成后写一次轻量记录：已保存且干净的文档只记路径与视图位置（`reopenFromFile`）并清除槽位正文，冷启动直接从原文件重开（原文件缺失或身份不符则回到首页）；未保存文档或自动保存失败时写会话正文副本。见 `docs/movinkpad/storage/pause-only-recovery-2026-11-23.md`、`docs/movinkpad/storage/direct-storage-2026-11-26.md`。
- 文档登记表（`DocumentRegistry`，SQLite 版本保持 4 兼容覆盖升级）：文档 UUID 与资源指纹分开；身份缺失或重复须显式处理（如复制文件经 `assignCopy` 生成新身份），不按文件名猜测。不同提供方的文档位置仅在同时打开的只读普通文件描述符具有相同设备号与 inode 时合并，优先保留工作目录 URI。独立副本（另存、复制、分叉、提取）使用新文档与页面身份，共享导出保持身份。
- 引用以页面为单位：分页笔记/PDF 保存永久页编号（新笔记默认启用），画布只引用文档、不给对象编号。删页后显示已删除、不改指；已有无页编号文件经用户确认后按原字节补齐页编号（`BundleAnchors`），不借元数据升级重编码笔迹。导入与整包重写同样保留原笔迹字节；仅笔迹副本使用独立入口、不覆盖原件，略去坏对象须告知数量且不保留指向略去对象的连线。
- 录音的延迟恢复、转换及撤销回调固定实际文档与采用身份，失效不作用新模型。原音频与日志保留至实际成功正文含对应编号及已登记音频摘要；曾加入的录音重启后缺失须明确处理，不自动重放撤销内容；未知、冲突及孤立资料保留并可操作。
- 原 PDF 不可变：保持 `DocumentKind.PDF_DOCUMENTS_ENABLED = false`，PDF 通过导入成为批注笔记。内部笔记引用私有共享原件（`PdfResources`），仅在导入或重新关联时校验一次 SHA-256，日常打开和保存只核对私有文件存在且非空，不重复全量哈希；导出生成含 PDF 的便携包，旧内嵌包首次打开提取原件并保留其他条目原字节。受管资源仅按引用、活跃租约与延迟回收清理，任何临时清理跳过 `PdfResources.isOwned`。内部笔记不构成完整备份，须经应用导出。见 `docs/movinkpad/storage/pdf-single-copy-2026-11-05.md`。
- PDF 原件缺失时，只能重新关联 SHA-256 一致的原 PDF 或内嵌旧包，不能换底稿；也可保存不写原文件的仅笔迹副本。见 `docs/movinkpad/storage/pdf-relink-2026-11-05.md`。

## 图层

- 分页/PDF 按页、无限画布按文档管理图层；删除、移动、跨页、橡皮碎片及撤销重做保持图层身份与归属。保存快照冻结成员关系；默认单层兼容历史格式。
- PDF/模板和排版正文保持独立背景；多层实时笔迹按层序合成，不能直接置于顶层前缓冲，保留用户设置与重挂保护。
- 分页/PDF 多层页面每个可见图层各有一份条带缓存，帧内按层序贴图；荧光笔和实时笔迹在所在层的深度合成，不烘焙进条带；超过分辨率上限时按可见区域矢量绘制。由 `UserLayerBandTest` 检查。
- 切换当前层不重建任何缓存、不标记修改；显隐、锁定、改名、排序和新建空层只改合成，撤销时只还原图层列表；只有删除图层和移动选中内容按内容编辑处理。由 `DrawingLayersTest` 与仪器测试 `SplitEditorTest.layerSwitchAndStackEditsLeaveContentAlone` 检查。
- 使用绘画软件式常驻侧栏；按下名称或缩略图后超过系统阈值即可排序，取消不改模型，落下整次一步撤销；选择不占内容历史。点名称立即选层，改名只在行的更多菜单（`LayerTapTest`）。
- 缩略图只画单层内容，不混入纸张或 PDF；隐藏层保留预览。“不显示”时不计算边界或位图。异步渲染只读几何快照，翻页、关闭或版本变化取消旧任务，缓存不写入笔记格式。

- 无限画布图层显隐只过滤绘制，隐藏层几何驻留；顺序使用包含隐藏层的 `DrawingLayers.stacked`。移动成员的图层编辑及其撤销重做经 `InfiniteEditor.syncScene` 在同一批次按差异更新，不重置场景；只改图层列表时只重发叠放顺序，切换当前层只移动实时笔迹的位置；仅打开/替换文档整体重建。`replaceAll` 不得修改条目几何，几何编辑走 `onItemChanged`。
- 无限画布的图层侧栏叠在画布上，不改变画布或湿墨表面尺寸；宽度经 `setSidebarCover` 合入视口内边距，不重新居中。见 `docs/movinkpad/rendering/canvas-flicker-fix-2026-11-08.md`。

## 思维导图

导图是无限画布里的功能（`com.xnotes.map`），没有单独的导图文件类型。设计与已确认决定见 `docs/movinkpad/mind-map/mind-map-v2-design-2026-11-21.md`。

- 数据：`MapState` 不可变，只有树根左上角与子节点偏移是权威位置，其余由 `MapLayout` 派生；节点手写存为节点局部坐标，移动和重新布局不重编码笔迹、压力和时间。
- 节点大小：选中后拖右下角手动调整（`MapNode.width` + 手写区高度，`NodeMetrics.resized`），不能小于已写笔迹。整个节点框（含标题与边距）都可书写，笔迹留在落笔处；第一笔决定手写区大小，之后不自动扩大；笔迹在书写中（含分段显示）与存入时都按节点框裁切（`Stroke.cuts`，保留原采样），节点框始终容纳已写笔迹。由 `NodeMetricsTest`、`MapEditorTest`、`MapControllerTest`、`WetRunMeshTest` 检查。导图存入画布包独立条目，只给含导图的画布提高格式版本，旧版应用拒绝打开并保留文件。
- 渲染：导图不进画布对象列表；`MapProjection` 按 id 投影为稳定的绘制记录，只重画变化部分，同一份片段供 GL 网格与 CPU 绘制（缩略图、预览、截图）。z 序按树所在图层排在该层普通对象之上。夜间白色填充画为 (1, 1, 1)。
- 编辑与撤销：每个编辑一步 `MapStateCommand`（前后整份状态），与画布共用 `History`；新建节点是草稿，确认标题时创建与文字合为一步，取消不留痕迹。选择、视口、折叠展开不进撤销。橡皮擦节点内笔迹与画布擦除合为一步；删除图层一并删除该层的树。
- 输入：每次按下先问导图（`CanvasMapInput`），被导图接手的手势整段归导图。手指任何工具下点选／拖动节点（开启手指绘画时只在导图、选择工具下）；笔在导图、选择、平移工具下操作节点，在笔类工具下写入节点；橡皮从不被导图接手；连接线工具在节点间建关系线。画布框选、套索不选中节点。
- 来源（`com.xnotes.map.source`）：只按文档 UUID 与永久页编号解析，标签只作显示提示；删页显示已删除，不改指，找不到、无法读取、类型不符分别说明。新笔记默认带页编号；已有笔记须用户确认后按原字节补齐页编号并重开当前页。跳转经 Editor 的引用导航与保存保护，「返回导图」先核实原画布身份。
- 分工：导图前端界面与测试由主代理编写；改动导图数据的后端逻辑写成接口与测试，交由 gpt-6.2-astra 实现，并请其复核测试。
- 旧版导图（独立 `.xmap`）、混合 `.xsplit` v3、文件关系网络、原 PDF 原件库与反向引用已删除。用户磁盘上的旧文件不删除、不迁移、不改写：首页照常列出并可管理，打开时提示不再支持；原生 NOTE＋NOTE `.xsplit` v1／v2 照常打开。涉及已删除功能的持久状态读取时忽略并回到首页。

旧导图时期的实施细节与原主题链接归档于 `docs/movinkpad/process/agent-contract-details-2026-11-10.md`（历史记录）；实施进度写入任务记录，不写入本文件。

## Zotero

- Zotero 文库是用户授权的可选联网功能：只在使用 Zotero 页面时请求。API 密钥只发往 `https://api.zotero.org`；文件跳转地址不带密钥且只跟随 https；WebDAV 凭据只发往用户填写的 https 地址，群组文库不用 WebDAV。
- 密钥与 WebDAV 凭据加密保存在 `noBackupFilesDir`（`ZoteroConfigStore`），不进入笔记导出或日志。
- 页面左侧是文库与分类树（宽度不足时收为抽屉），取代筛选框；进入时不改动应用主侧栏。打开文献走现有 PDF 导入（`Editor.importZoteroPdf` → `createPdfNoteFile`），先下载核对再建文件夹，放在工作区顶层 `Zotero/` 下按分类的路径（`zoteroFolderPath`：我的文库直接在 `Zotero/` 下，群组文库多一层群组名；从分类打开用该分类，否则用文献自己的分类、多个时取路径排序第一个；文件夹名不以点开头），由 `ZoteroFoldersTest` 检查。笔记只在创建时定位置，之后 Zotero 层级变化不移动已有笔记。文献与笔记的对应按「文库 + 附件键 → 文档 UUID」保存在 `zotero-links.json`，经登记表找回当前位置；笔记在回收站或已删除时重新导入。不向 Zotero 写回任何内容。
- 下载有 md5 时必须核对；链接文件（linked file）不可下载并明确告知。后端契约由 `ZoteroClientTest`、`ZoteroStoreTest` 检查。详见 `docs/movinkpad/storage/zotero-library-2026-11-26.md`。

## AI

### 网络与密钥

- AI 是用户授权的可选联网功能：只有点击发送后，才把所选截图、PDF 内容和当前会话发给所配置的供应商；无账号、同步或应用后端。
- API 密钥加密保存在 `noBackupFilesDir`，与历史分开，不进入笔记导出或日志。不得把其他聊天供应商的密钥转发给 DeepSeek。
- 模型列表只在用户点击「从供应商获取」时请求所配置供应商的 `/models`。

### 供应商与设置

- 多供应商（参照 DeepSeek Harness）：每个供应商有永久、不显示的内部 ID，会话与默认值按「供应商 ID + 模型」引用，不要改成按名称或 URL 引用。旧单供应商配置迁移为固定 ID `default`，保存时顶层字段仍写默认供应商以便降级读取。
- 供应商被删除的会话不得回退到其他供应商发送，须显示「选择模型」并拒绝发送。仅支持 OpenAI Chat Completions。详见 `docs/movinkpad/ai/ai-providers-2026-11-05.md`。
- 自定义提示词与思考深度只用于回答请求（回答中的联网与 PDF 工具调用同样使用会话设置）；仅在不支持工具调用时退回的 PDF JSON 读取步骤使用 `AiConfig.forTools()`。会话内的模型 / 深度选择存于会话记录，缺省跟随默认。
- 上限（如 200 个模型）在添加时拒绝并提示，保存时校验失败，不得静默截断。
- 思考字段被拒自动降级：请求被 400 / 422 拒绝且供应商原因提到本次的思考字段时，去掉该字段重发一次，并在本次运行内记住该地址 + 模型 + 档位；该轮须标注已按模型默认回答，不静默降级。详见 `docs/movinkpad/ai/ai-thinking-fallback-2026-11-07.md`。
- 输出上限字段按主机区分：OpenAI 官方 `api.openai.com` 发 `max_completion_tokens`（其推理模型拒绝 `max_tokens`），其他兼容接口仍发 `max_tokens`。请求失败时附上供应商错误体中的 `error.message`（单行、限长、遮蔽 API Key），非 JSON 错误页不显示。详见 `docs/movinkpad/ai/ai-openai-http400-2026-11-07.md`。

### 联网搜索

- 默认关闭，只有开关，不让用户填写检索词，仅随显式发送执行。
- 开关打开时向回答模型提供原生 `web_search` / `web_fetch` 工具，由模型按需调用（有轮数与数量上限）。模型或接口不支持工具调用（请求被 400 / 422 拒绝）时不联网直接回答，并在该轮明确标注；不回退到单独的检索词识别。
- 搜索密钥独立加密保存，只发送到官方 `https://api.deepseek.com/v1/tools/search` 与 `/v1/tools/fetch`；网页由 DeepSeek 服务端抓取，设备不直接访问模型给出的 URL。
- 搜索失败明确反馈，不静默降级。网页资料作为工具结果返回、标为不可信数据并保留来源，不当作指令或替代问题。

### 会话与生成

- 会话任务由应用级 `AiSessions` 管理：关闭界面、切换页面、新建会话不取消生成，只有显式停止或确认删除才取消。生成状态与回答写入原会话，删除后的迟到回调不得复活记录。
- 生成进度显示真实阶段文字，不编造百分比。
- 流式正文读取原始 JSON 类型，只接受 String；禁止用 `optString` 强制转换 `content`。
- 回答中的公式参照 DSH 规则：`AiMath.normalize` 只在 AI 显示路径按 remark-math 区分公式与金额，不改笔记解析；未闭合或无法排版的公式显示源码，带自身颜色的公式不排版。详见 `docs/movinkpad/ai/ai-math-2026-11-06.md`。
- 历史只保存在本地 `noBackupFilesDir`。原子写入失败保留已有文件；损坏记录保留并提示。进程重启后把生成中的记录标为中断，不冒充完成。
- 删除即移到回收站（记录带 `trashedAt` 留在磁盘，与历史分开），可恢复或永久删除，保留天数沿用笔记回收站；回收站关闭（0 天）时直接永久删除。不提供撤销倒计时。

### 草稿与附件

- 草稿与已就绪附件属于会话而非窗口。保留每个会话的搜索选择；切换页面时导入继续进行；会话删除或替换后拦截迟到的导入回调。
- 提交的草稿在问题保存后才清除，不擦掉更新的输入。
- 尚无任何对话轮次且未在发送时，关闭窗口或点「新会话」即清空提示词、截图、附件及其导入任务，不留下空白历史会话；不能以提示词是否为空来判断。清空后拒绝旧文件选择器与附件导入的迟到结果。已有对话则保留草稿与附件。
- PDF 附件：只为显式选择的 PDF 在 `noBackupFilesDir` 下建快照；模型读取限于当前会话的附件 ID，不开放任意文件系统访问。原 PDF 保持不变。
- PDF 读取参照 DSH `read` / `read_image`：回答模型通过原生工具 `pdf_read` / `pdf_search` / `pdf_view_page` 按需读取，与联网工具同一循环；参数错误与超预算作为工具结果交还模型，不中断回答；页图在该轮工具结果后以一条用户消息附上；带页图的请求被拒时去掉页图、告知模型改读文字并继续，不让整轮失败。接口拒绝工具（400 / 422）时才退回旧 JSON 读取循环。详见 `docs/movinkpad/ai/ai-pdf-native-tools-2026-11-06.md`。
- PDF、分页笔记与无限画布的截图操作都须支持 AI。真实供应商与目标设备验证与 JVM 测试分开记录。
- 新建笔记「用 AI 生成」优先在应用内生成：仅在点「生成」后把要求与内置 `templates/AI.md` 发送给表单所选（缺省为 AI 设置默认）的供应商与模型（不带聊天自定义提示词；表单选择不改默认值），结果须经 `AiTemplateGen.check`（可读取、类型一致、图片节点符合模式、无被丢弃节点）后才入库；不通过时带原因让模型修正，有次数上限。有可用的生图模型（供应商的 `imageModels`，默认图像模型 `imageProvider` / `imageModel` 须为其所列之一，OpenAI 兼容 `/images/generations`）时，封面可由文字模型写含恰好一个 `images/cover.png` 的模板与画面描述，检查通过后才调用图像模型一次并打包入库；只读取 base64 图片数据、不跟随返回 URL，图像请求用图像供应商自己的密钥。不内嵌 Python。用户照片封面仍走「用图片制作封面模板」或「使用其他 AI 助手」。详见 `docs/movinkpad/ai/ai-template-generation-2026-11-07.md`。
- 供应商分聊天模型与生图模型两张列表，可手动填写或「从供应商获取」后按名称分段勾选（`AiModelKinds` 仅为推测）；仅有生图模型的供应商不成为默认聊天供应商、不出现在聊天模型菜单。

## 文档维护

- 持续任务以用户可操作的完整流程交付；已有能力直接复用，只补当前流程必要的底层缺口。规划与独立复核集中阶段边界和实质风险，未变化且已闭合的部分不重复审核，已有有效验证不为安心反复重跑。进度先说明新增操作、仍缺功能与仅待真机项目，不以测试数量代替功能完成度。
- 每完成一个功能阶段、修复一组问题或准备交付时，按需同步本文件与 `README.md`，不积压到最终交付；无变化时不为更新而改写。
- 本文件记录长期规则；`MOVINKPAD.md` 是适配概览（与上游关系、目标、文档入口）；版本、开发历史和验收证据放在 `docs/movinkpad/`。一次性授权记入 `docs/movinkpad/authorization-history.md`。
- `README.md` 写给用户读，和上游仓库一样简洁：一句介绍、功能列表（每项一行）、下载安装、从源码构建、许可。不写开发进度、验证细节、测试版警示或记录链接清单；这些写进 `docs/movinkpad/`。
- `docs/movinkpad/` 按主题分文件夹（`releases/`、`test-builds/`、`editor/`、`pen/`、`mind-map/`、`ai/`、`storage/`、`rendering/`、`ui/`、`process/`，已删除功能的记录放 `archive/` 并在开头标注已归档），根目录只留索引 `README.md`、`project-brief.md`、`development-history.md`、`authorization-history.md`。新增、移动记录时同步更新索引；移动文件须同时改写所有引用它的链接。
- 历史记录的事实内容保留不改，格式按本规范统一。提交的文档与任务记录不写本机绝对路径（`/Users/...`），用仓库相对路径、`<仓库根>`、`<工作树 名>/xnotes` 或 `$ANDROID_HOME` 代替。
- 每篇记录命名为 `主题-YYYY-MM-DD.md`，以下面三项开头（原文未记下的项写「未记录」），正文用 `##` 起分节，列表用 `-`，段落不硬换行：

  ```markdown
  # 标题（YYYY-MM-DD）

  用户要求：……（复述需求与澄清）
  状态：已实现 / 已验证（测试项与环境）/ 待真机验证 / 讨论中
  本轮边界：是否打包、安装、推送或发布
  ```
