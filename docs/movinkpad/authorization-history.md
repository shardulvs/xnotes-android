# 一次性授权与合并记录（2026-11-05 整理）

用户要求：整理 `AGENTS.md`，只保留长期规则；以下一次性授权、合并与阶段边界从原 `AGENTS.md` 原文移入，按日期排列，供追溯。
状态：仅为历史记录。各条授权只对当次有效，不约束后续工作；其中仍有效的技术规则已归入 `AGENTS.md` 对应主题。
本轮边界：文档整理，不打包、不安装、不推送。

## 2026-10-31

- 用户于 2026-10-31 最新要求本次直接在本机编译，覆盖此前“不在本机编译”的约定；使用 JDK 21，遵守执行环境权限。

## 2026-11-02

- 用户于 2026-11-02 确认当前分屏版本足够，授权打包覆盖早期 XNotes 的 Release；交付包使用 `com.xnotes.movinkpad`，独立测试包仍为 `com.xnotes.movinkpad.splitpreview`。不把打包授权扩展为 GitHub 推送或商店发布。
- 2026-11-02 用户要求本轮退出分屏后的实时笔迹修复不要直接打包 APK；只修改与验证代码，后续交付构建需用户另行要求。涉及前缓冲/Surface 重挂的显示修复必须区分源码验证与目标 GPU 真机验证。
- 用户随后于 2026-11-02 明确授权将上述修改打包并发布 APK，覆盖本轮先不打包约定。Release 80 沿用原应用身份和签名；发布说明必须保留实时笔迹修复尚待真机确认的边界。

## 2026-11-03

- 用户于 2026-11-03 要求：每完成一个功能阶段或修复并通过相关验证后，自动提交到本地 Git，无需再次询问；推送 GitHub 仍由用户手动操作或明确要求后执行。此约定覆盖此前“未经要求不提交”的限制，不授权自动推送、打包或发布。
- 2026-11-03 用户要求合并分屏与主分支；本地 `master` 已快进合入 `codex/split-workspace`，不再维持主分支仅含分屏前功能的边界。原分屏分支保留；未经要求仍不推送。
- 2026-11-03 用户在本服务器提供原签名密钥，要求 Debug 与 Release 共用。通过忽略提交的 `keystore.properties` 配置两种构建；不要覆盖服务器默认调试密钥、提交密钥或密码。证书 SHA-256 为 `A0:45:3B:7B:E6:C0:C8:23:9E:86:16:20:86:12:C4:12:CF:50:1D:A8:89:8C:7A:04:50:CC:92:3C:8E:35:84:51`。此要求不改变各构建的包名，也不授权本轮打包或安装。
- Ask AI development (2026-11-03): do not package APKs unless requested again. PDF, paged notes and infinite canvas screenshot actions must all support Ask AI. Real provider and target-device verification remain separate from JVM tests.
- 用户于 2026-11-03 随后授权导出 AI 独立测试 APK，使用 `-PaiPreview=true`，包名 `com.xnotes.movinkpad.aipreview`，不得覆盖正式版或双窗格测试版。此授权不包含提交、推送或设备安装。
- AI 设置（2026-11-03）：……本轮不打包 APK。（技术规则已移入 `AGENTS.md`「AI → 供应商与设置」。）
- AI chat interaction (2026-11-03): …… This interaction stage is code/test only; do not package APKs without a new request.（技术规则已移入 `AGENTS.md`「AI → 草稿与附件」。）
- Document registry migration (2026-11-03, in progress): …… No APK/install/push for this stage; the user subsequently authorized local integration into master.（技术规则已移入 `AGENTS.md`「存储、PDF 与迁移」。）
- 2026-11-03 用户授权将黑白层级与字号、间距规范打包为 Release 81（本地交付，同一身份和签名）；不包括推送或 GitHub Release。Release 构建的 buildDirectory 放到 iCloud 同步目录之外（见 Release 记录），避免出现 `… 2.*` 重复文件。
- 2026-11-03：插入空白在分页文档（笔记/PDF）分屏时属于顶部共用工具；工作区有画布时移至分页文档名称栏，画布不显示。布局按打开的文档类型分配，不随焦点切换。本轮只实现与验证，不打包 APK。
- 2026-11-03：用户要求将 AI 工作树合入主工作区，保留主分支已有 UI（灰阶、字号/间距 tokens、工具栏分配）；本轮不开始 UI 大改，不打包或推送。
- 用户随后于 2026-11-03 授权导出 AI preview3 覆盖测试包：`com.xnotes.movinkpad.aipreview` / versionCode 3，沿用 preview2 签名；不覆盖正式版，不包含设备安装或推送授权。
- 用户随后于 2026-11-03 授权制作正式 Release 82：包名 `com.xnotes.movinkpad`、versionCode 82，沿用正式版历史签名，启用 R8/资源压缩且关闭 debuggable。仅本地交付，不安装、不推送或发布 GitHub Release；继续保留现有 UI。
- 2026-11-03 用户在 UI 与翻译大改后授权代码检查并构建可覆盖安装的正式 Release 83；沿用 `com.xnotes.movinkpad` 和历史签名。仅本地交付，不包含真机安装、推送或 GitHub Release。
- 2026-11-03 用户在两轮提交核对后授权打包正式 Release 84，包含 AI 设置、新会话默认、默认提示词与侧栏修复；沿用 `com.xnotes.movinkpad` 和历史签名，仅本地交付，不安装、不推送或发布 GitHub Release。
- 用户随后于 2026-11-03 授权推送 `master` 并发布 GitHub Release 84（标签 `v0.9.7-movinkpad.84`）。此授权仅限本次，后续推送和发布仍需明确要求。

## 2026-11-04

- 用户于 2026-11-04 授权本地打包正式 Release 85，包含退出 PDF 分屏的前缓冲调整及 AI 未开始对话输入区清理；沿用 `com.xnotes.movinkpad` 和历史签名，提高 versionCode 以支持覆盖安装。仅本地交付，不包含设备安装、推送或 GitHub Release；前缓冲效果及平台交互仍待目标设备验证。
- 用户随后于 2026-11-04 授权打包交付 Release 86，用于测试湿墨层生命周期候选修复；沿用正式包名和历史签名、递增 versionCode。仅本地交付，不安装用户设备、不推送或发布 GitHub Release；尚未确认候选修复消除目标设备半屏刷新现象。
- Release 86 真机反馈无改善后，用户于 2026-11-04 授权打包 Release 87，测试分页编辑器重挂时替换湿墨 View 的下一候选；沿用正式身份与签名，仅本地交付 APK，目标设备效果仍待确认，不扩大为 GitHub 发布授权。
- 用户随后于 2026-11-04 确认 Release 87 解决原 PDF 退出空分屏后的半屏实时笔迹问题。（重挂规则已移入 `AGENTS.md`「文档打开与分屏」。）
- 用户于 2026-11-04 在远端 AI 更新合并后授权本地打包 Release 88 测试；沿用正式包名及历史签名、递增 versionCode，保留 Release 87 湿墨修复。仅本地交付，不安装、不推送或发布 GitHub Release；多截图、浮窗历史及原生联网工具仍需真实供应商和目标设备验收。
- 用户随后于 2026-11-04 再次授权拉取远端并构建 Release 89，包含 AI 回收站及搜索栏更新；沿用正式身份与历史签名，仅本地交付，不安装、不推送或发布 GitHub Release。

## 2026-11-05

- 单份 PDF：此阶段不打包 APK、不安装、不推送；平台及目标设备验收仍待执行。（技术规则已移入 `AGENTS.md`「存储、PDF 与迁移」。）
- 通用按键录入：用户授权本功能新建远端分支并推送；随后于 2026-11-05 确认合入本地 master，继续不打包 APK，本次合并不包含主分支推送。（技术规则已移入 `AGENTS.md`「笔输入」。）
- 图层第一版（`drawing-layers` 开发分支）：本次仅代码验证；用户授权将 `drawing-layers` 推送远端，不授权打包、安装或发布 Release。
- 2026-11-05 用户授权将 drawing-layers 合入本地 master，包含图层侧栏、直接拖拽和缩略图范围模式；保留主分支单份 PDF、通用按键及焦点高亮逻辑。不包含打包、安装或推送授权。

### 本机交付授权与文档合并补充

- 2026-11-05 用户要求拉取远端主分支与新增功能分支，分别本地打包独立测试 APK；旧 AI/分屏专用测试包不再维护，可清理旧测试产物。各分支使用独立工作树、构建目录及 `com.xnotes.movinkpad.branchtest.<id>` 包名，保留原签名，不覆盖正式版；交付时报告包名和源码提交。保留用户未提交修改，不将不同功能分支擅自互相合并。本次不包含设备安装、推送或 GitHub Release。
- 2026-11-05 用户随后授权将当前主分支打包为正式覆盖更新 Release 90，沿用 `com.xnotes.movinkpad` 和历史签名，递增 versionCode；只本地交付，不安装、不推送、不发布 GitHub Release。图层和按键录入分支保持独立。
- 2026-11-05 用户要求再次拉取远端 master 并打包，授权本地交付 Release 91：包含已在远端主分支合入的图层、通用按键及共享 PDF 存储，沿用正式包名和签名、递增版本。不安装用户设备、不推送或发布 GitHub Release；设备与真实 SAF 迁移验收仍单独记录。
- 随后用户要求拉取远端更新并合并。本次获取 `6a93afc4`，仅合并协作规则文档重组；本地分支构建隔离与版本递增规则归入对应主题，Release 90/91 及测试包授权移入本节。未改应用代码，未打包、安装或推送。检查文档链接、冲突标记、差异空白和原有用户修改；无需重跑应用测试。README 当前功能、交付和构建入口仍准确，无需改写。
- 用户随后要求拉取远端并打包主分支覆盖更新，本次授权本地交付 Release 92（远端 `e83cb20d`），沿用正式包名、原签名及递增版本号。不包含推送、安装用户设备或 GitHub Release；原有未提交修改保留。
- 用户再次要求拉取最新主分支并打包可覆盖安装的 APK，随后明确将显示版本号递增到 `0.9.8`。本次本地交付 Release 93 / versionCode 93，沿用正式包名和历史签名；不安装用户设备、不推送或发布 GitHub Release。

- 2026-11-05 用户授权将本地 `master` 推送远端 `origin`，包含「关于」页改为指向 `Hshevin/xnotes-android`（Issues、Releases、许可证，上游署名），以及此前未推送的 PDF 重新关联与无限画布黑屏调查记录。仅本次推送，不包含打包、安装或 GitHub Release。
- 用户要求拉取远端并更新 APK，随后明确纠正为「不要发布 Release，只打包」。本次仅本地交付 0.9.8 / Release 94，沿用正式身份和签名、递增 versionCode；不推送、不安装用户设备、不发布 GitHub Release。

## 2026-11-06

- 用户于 2026-11-06 要求推送远端：推送本地 `master`（含关闭 / 切换文档误删私有 PDF 原件的修复、重新关联与仅笔迹副本）到 `origin/master`。此授权仅限本次，不包含打包 APK、安装或 GitHub Release。

- 用户要求「打包主线最新提交」。本次拉取并合入远端 `ae3e54b7`，本地交付 0.9.8 / Release 95，沿用正式包名和原签名、递增 versionCode；不推送、不安装用户设备、不发布 GitHub Release，保留已有本地修改。

- 用户随后于 2026-11-06 提供本机构建的 Release 95 APK 并要求发布：补提交 versionCode 95，推送 `master` 与标签 `v0.9.8-movinkpad.95`，发布 GitHub Release（附 APK 与 SHA256SUMS.txt）。仅限本次，不包含设备安装。

## 2026-11-06 原生思维导图第一版

用户要求「新建工作树，先做出第一版」，明确使用原生 Kotlin、独立文件格式，功能参考 XMind，但不需要 XMind 格式兼容。建立独立工作树 `mind-map/xnotes` 与本地分支 `codex/mind-map`，基于 `47256b5a`；相关验证通过后依长期规则自动本地提交。本轮没有打包 APK、安装、推送、合并或发布授权。

## 2026-11-06 思维导图与文件关系网络扩展

用户授权在当前工作树检查、规格化并持续实现上述功能、运行验证、更新文档及本地提交；明确不授权 APK 打包、设备安装、推送、合并其他功能分支或 Release。当前分支 codex/mind-map，原有改动检查为空。本轮落地多来源／普通关系与自由节点的增量，完整阶段及未完成项保存在 archive/graph-network-2026-11-06.md；不宣称整体完成。

- 用户于 2026-11-06 要求合并到主分支：将 `worktree-ai-markdown-latex`（`e49b612e`，AI 回答 LaTeX 公式排版）与 `worktree-ai-pdf-native-tools`（`d716ef7e`，AI 读取 PDF 改为原生工具调用）以 `--no-ff` 合入本地 `master`，保留两条原分支。合并后全部 JVM 单元测试（2720 项）通过、仪器测试可编译。仅本地合并，不包含推送、打包 APK、安装或 GitHub Release。
- 用户于 2026-11-07 要求合并到主分支：将 `worktree-ai-openai-400`（`48c7729c`，OpenAI 官方接口改发 `max_completion_tokens`、失败提示附供应商原因）以 `--no-ff` 合入本地 `master`，保留原分支。该分支基于合并前的 `master`，合并结果与已通过全部 JVM 单元测试（2724 项）的分支代码一致。仅本地合并，不包含推送、打包 APK、安装或 GitHub Release；真实 OpenAI 密钥复测待用户执行。
- 用户随后于 2026-11-07 要求推送远端：将本地 `master` 推送到 `origin/master`（`Hshevin/xnotes-android`），包含 AI 回答 LaTeX 公式、PDF 原生工具读取、OpenAI HTTP 400 修复及此前未推送的无限画布分屏诊断记录 `47256b5a`。仅限本次推送，不包含打包 APK、安装或 GitHub Release。
- 用户于 2026-11-07 要求「完工之后把改动合并到主分支，然后重新检查一遍主分支的代码」：将 `worktree-ai-template-gen`（应用内模板生成、图像模型封面、界面交互修正）以 `--no-ff` 合入本地 `master`（`40f01a18`）；复查主分支发现 PDF 页图被不支持图片的模型拒绝时整轮失败，修复后经 `worktree-master-review`（`439ca643`）合入（`5f222ee7`）。两条原分支保留。复查环境：独立工作树中全部 JVM 单元测试 2740 项通过、仪器测试可编译、Debug APK 可构建（仅作构建检查，未交付）。主工作区旧 `app/build` 的 DEX 增量缓存导致该目录下 `dexBuilderDebug` 失败，同一代码在新构建目录中正常，属本机缓存问题。仅本地合并，不包含推送、打包交付、安装或 GitHub Release。

## 2026-11-07 本机打包与日志推送

- 用户要求「拉取更新并打包覆盖更新 apk，不要发布 release，自动把打包日志推送远端」。本次合入 `origin/master` 的 `6f34c664`，构建 0.9.8 / versionCode 96、沿用正式包名与原签名。授权推送打包日志、验证记录及对应版本/合并提交至 `origin/master`；不发布 GitHub Release、不上传 APK、不安装用户设备。保留原有本地未提交修改。

## 2026-11-07 思考参数降级合并与推送

- 用户要求「合并并推送」：将 `worktree-ai-thinking-fallback`（`04725967`，GPT-4o 等模型拒绝思考字段时去掉重发、本次运行内记住并标注）以 `--no-ff` 合入本地 `master`；因远端已有 Release 96 打包与日志提交，先合并 `origin/master`（仅 `authorization-history.md` 冲突，两侧记录均保留），再推送 `master` 到 `origin/master`。推送内容包括此前仅本地合并的应用内模板生成、图像模型封面、界面交互修正与主分支复查修复。仅限本次推送，不包含打包 APK、安装或 GitHub Release。

## 2026-11-07 无限画布退出分屏黑区候选合并

- 用户要求「合并到主分支」：授权将 `codex/canvas-split-black`（修复提交 `c4f30567`）以 `--no-ff` 合入本地 `master`，保留原修复分支。主分支合并前为分支基线 `0b35d341`，工作区干净；合并不引入 `codex/render-lifecycle`。应用及测试源码与已通过 687 项相关 JVM/Robolectric 测试、源码及 Android 测试 Kotlin 编译的候选一致，仅增加本次合并记录，不重复运行无代码变化的测试。黑区效果及目标 GPU 验收仍待真机确认。本次不包含推送、打包 APK、设备安装或 GitHub Release。
- 用户再次要求拉取更新并打包覆盖更新 APK，不发布 Release，自动推送打包日志。本次快进到 `0b35d341`，交付 0.9.8 / versionCode 97，沿用正式身份和原签名；推送本轮版本与日志提交至 origin/master，不上传 APK、不发布 GitHub Release、不安装用户设备。原有三处本地修改单独保护并恢复。

## 2026-11-07 模型自选与生图模型合并推送

- 用户要求「合并到主分支并推送」：将 `worktree-ai-template-models`（`46dc22a7`，供应商分聊天 / 生图模型、新建笔记生成模板时自选文字与图像模型）以 `--no-ff` 合入本地 `master`；合并 `origin/master` 的 Release 97 记录（仅 `authorization-history.md` 冲突，两侧均保留）后推送 `master` 到 `origin/master`。本地 `master` 此前已含另一任务授权合并、尚未推送的无限画布分屏黑区候选修复（`c4f30567` 等，其黑区效果与目标 GPU 仍待真机确认），按本次「推送主分支」一并推送。仅限本次推送，不包含打包 APK、安装或 GitHub Release。
- 用户再次要求拉取更新并打包覆盖更新 APK，不发布 Release，自动推送打包日志。本轮快进到 `0b7a9f30`，本地交付 0.9.8 / versionCode 98，沿用正式身份与原签名；授权推送本轮版本及日志至 origin/master，不上传 APK、不发布 GitHub Release、不安装用户设备。原有三处本地修改保留，画布黑屏候选修复仍待目标设备验收。

## 2026-11-07 无限画布取消分屏合并

- 用户要求「把结果合并主分支」：将 `worktree-canvas-no-split`（`11481dd8`，无限画布专供画画与草稿、不进入分屏）以 `--no-ff` 合入本地 `master`（`2f6373b5`），保留原分支。合并前 `master` 为分支基线 `0b7a9f30`、工作区干净，沿用该分支已通过的编译与 2755 项 JVM 测试结果，不重复运行；仪器测试与目标设备验收未执行。已合入的分屏黑区候选修复保留，不改动 `codex/render-lifecycle`。本次不包含推送、打包 APK、设备安装或 GitHub Release。

## 2026-11-07 第一批渲染诊断回迁

- 用户要求「先整理第一批诊断和 Surface 捕获的回迁补丁，保留主线现有的 View／湿墨层替换保护，仔细审查后再合并，暂时不要打包测试」。本次授权在独立回迁分支整理该批补丁、完成静态审查后合入本地 master；保留原渲染分支与回迁分支。不编译、运行测试、打包、安装、推送或发布，不将历史测试结果视为适配后的验证。基线、实际范围与审查结论见 [回迁记录](rendering/render-diagnostics-backport-2026-11-07.md)。
- 已执行：`codex/render-diagnostics-backport` 的诊断 `b500aa1a`、捕获 `217531ee` 及文档 `db16f8df` 经独立静态复核后，通过 `276349a1` 以 `--no-ff` 合入本地 master；合并前为 `986781e5`、工作树干净，合并无冲突，app 源码与已审分支相同。未执行编译、测试、打包、安装或推送，未删除任何分支。

## 2026-11-07 第二批稳定布局回迁

- 用户在第二批稳定工具栏／窗格布局方案后要求「可以做测试，你继续推进合并」。本轮授权整理该批回迁、独立审查、编译和测试，并在相关验证通过后合入本地 master；保留原分支。不推送或发布，测试 APK 生成／模拟器安装按本轮具体确认执行。范围、环境与实际结果见 [第二批记录](rendering/stable-pane-layout-backport-2026-11-07.md)。
- 用户随后明确选择「本轮只用编译和 JVM 结果合并，窗口测试另行安排」。据此以已通过的生产／仪器源码编译、2779 项 JVM 测试及独立静态审查作为本批本地合并依据；10 项新增窗口测试仅保存源码、未运行。本轮不生成 APK、不安装或运行模拟器，不推送或发布。
- 已执行：`codex/stable-pane-layout-backport`（`b3063ee2`、`c949a778`、`4d43edf3`）通过 `076ba353` 以 `--no-ff` 合入本地 master，原主线 `b9beeb77` 的诊断审查／任务记录原样保留；合并无冲突，应用／测试源码和构建配置与已验证回迁分支一致。保留原渲染及回迁分支；窗口测试与目标 GPU 验收待安排，未打包、安装、推送或发布。

## 2026-11-07 第三批光晕缓存回迁

- 用户要求「继续整理下一批回迁补丁，保留主线的 View／湿墨层替换保护，仔细审查并通过编译和 JVM 测试后再合并，窗口测试另行安排」。本轮选取历史 `8fb67676` 的光晕缓存 context／缓冲重建失效处理，授权整理、独立审查、源码编译、JVM 测试及本地合并；保留原分支，不运行 EGL／窗口仪器，不打包、安装、推送或发布。范围与实际结果见 [第三批记录](rendering/halo-cache-backport-2026-11-07.md)。
- 已执行：`codex/halo-cache-backport` 的 `5c662654`、`b25ca951` 同步最新主线后，通过 `798bb008` 以 `--no-ff` 合入本地 master，合并前为 `eed318ac`。生产与仪器源码编译通过、248 套件 2784 项 JVM 全部通过，主线 View／湿墨层保护未变；保留原渲染及三条回迁分支，EGL／窗口和真机 GPU 未验。本轮未打包、安装、推送或发布，不继承下方另一任务的推送授权。

## 2026-11-07 主分支推送（供服务器手动编译）

- 用户要求「先推送远端，让服务器跑编译」，并说明会让服务器手动编译（仓库未配置 CI）。合并 `origin/master` 的 Release 98 记录 `b5175e8e`（仅本文件冲突，两侧均保留，`README.md`、`app/build.gradle.kts` 自动合并）后推送本地 `master` 到 `origin/master`。推送内容包括此前仅本地合并的无限画布取消分屏、第一批渲染诊断回迁与其合并后审查记录、第二批稳定窗格布局回迁；这些批次的窗口仪器测试与目标设备验收仍未运行。仅限本次推送，不包含打包 APK、安装或 GitHub Release。

- 用户要求拉取更新并打包测试版 APK，明确不要覆盖更新，并自动推送打包日志。本轮快进至 `eed318ac`，使用主线独立测试身份 `com.xnotes.movinkpad.branchtest.master` / versionCode 2，与正式版并存；原 master test1 如已安装则更新为 test2。仅本地交付 APK，推送本轮文档及日志，不发布 GitHub Release、不上传 APK、不安装用户设备。

## 2026-11-07 测试夹具修复合并与推送

- 用户要求「先合并远端推送」：将 `worktree-split-test-fix`（`dcfc2eb9`，`SplitEditorTest` 保存分屏用例改为两份不同文档，修正 master test2 中因文档 ID 重复导致的失败）合入，并合并 `origin/master` 的 master test2 打包记录 `fa796b89`（无冲突），然后推送本地 `master` 到 `origin/master`。一并推送此前仅本地合并的第三批光晕缓存失效回迁（`798bb008`，2784 项 JVM 通过，EGL／窗口仪器未运行）。夹具修复仅编译，模拟器重跑待执行。仅限本次推送，不包含打包 APK、安装或 GitHub Release。

## 2026-11-07 第四批渲染快照回迁

- 用户要求继续下一批，保留主线 View／湿墨层替换保护，独立审查并通过编译和 JVM 测试后合并，窗口测试另行安排。本轮选取历史 `d292cc2b` 的图片绘制／录音关联快照及必要通知，授权源码编译、JVM 测试及本地合并；保留原分支，不运行 EGL／窗口仪器，不打包、安装、推送或发布。不继承其他任务的交付或推送授权。范围与实际结果见 [第四批记录](rendering/render-snapshot-backport-2026-11-07.md)。
- 已执行：`codex/render-snapshot-backport`（`e53e458e`、`5cf679ef`、`6d93cf42`）通过 `2f960218` 合入本地 master，合并前为 `af42ec49`、工作树干净，无冲突；独立审查无必修，生产及仪器源码编译、251 套件 2799 项 JVM 全通过。合并后源码／构建配置与验证分支一致，主线保护及窗口测试待确认记录保留。保留所有分支，本轮未打包、安装、运行 EGL／窗口仪器、推送或发布。

## 2026-11-07 第五批完整场景批次回迁

- 用户要求「继续整理第五批回迁补丁，保留主线的 View／湿墨层替换保护，仔细审查并通过编译和 JVM 测试后再合并，窗口测试另行安排」。本轮选取历史 `1e80c6f5` 的完整场景批次发布及 SVG 提交后调度，授权源码编译、JVM 测试和本地合并；保留原分支，不运行 EGL／窗口仪器，不打包、安装、推送或发布。不继承其他任务的交付或推送授权。范围与实际结果见 [第五批记录](rendering/scene-batch-backport-2026-11-07.md)。
- 已执行：`codex/scene-batch-backport`（`996cb46e`、`f9eda215`、`99988c8e`）通过 `cb8d1e61` 合入本地 master，合并前为 `175785ce`、工作树干净，无冲突；两路独立审查无阻断，生产及仪器源码编译、253 套件 2817 项 JVM 全通过。合并后源码／构建配置与验证分支一致，主线替换保护保留。仅关闭 S-5 的源码读取问题，真实 SVG 异步、EGL／窗口及目标 GPU 未运行；保留全部分支，本轮未打包、安装、推送或发布。

## 2026-11-07 第六批图片解码回迁

- 用户要求「继续整理第六批回迁补丁，保留主线的 View／湿墨层替换保护，仔细审查并通过编译和 JVM 测试后再合并，窗口测试另行安排」。本轮选取历史 `e697a84a` 的 decoder 子片及主线必要接线，授权源码编译、JVM 测试和本地合并；保留所有分支，不运行 EGL／窗口仪器，不打包、安装、推送或发布，不继承其他任务的授权。范围与实际结果见 [第六批记录](rendering/image-decode-backport-2026-11-07.md)。
- 已执行：`codex/image-decode-backport`（`74df5c86`、`6b13d461`、`9db07cb1`、`a643947c`）通过 `705bfa49` 合入本地 master，合并前为 `2a525106`、工作树干净，无冲突；两路独立审查及新增 CPU 回归复核无阻断，生产／仪器源码编译、256 套件 2836 项 JVM 全通过。合并后源码／构建配置与验证分支一致，主线替换保护及前五批保持。实际编辑器重挂、EGL／窗口与目标 GPU 未运行；保留所有分支，本轮未打包、安装、推送或发布。

## 2026-11-07 渲染回迁审查修复合并与推送

- 用户要求「合并再推送远端」：将 `worktree-fix-render-followups`（`9568645f`～`917f83a8`：第六批图片显示倒退 B6-1/2/3/5、P-1/P-5、S-1/S-2/S-3/S-6、D-1/D-3、U-1 剪贴板提示、P-6、U-4 新建画布直接打开及记录）以 `--no-ff` 合入本地 `master`，保留原分支；合并前 `master` 为分支基线 `9181dde7`，远端无新提交。随后推送 `master` 到 `origin/master`，一并推送此前仅本地合并的第四至六批渲染回迁及审查记录（共 17 个提交）。依据：编译与全量 2843 项 JVM 通过；EGL／窗口仪器、模拟器与目标设备未运行。D-2 经用户决定保持现状。仅限本次推送，不包含打包 APK、安装或 GitHub Release。

## 2026-11-08 主线独立测试包与日志推送

- 用户要求拉取更新并打包测试版 APK，不覆盖正式版，自动推送打包日志。本轮快进至 `6f00c91b`，交付主线独立测试身份 `com.xnotes.movinkpad.branchtest.master` / versionCode 3，沿用原签名；已有 test2 更新为 test3，正式版独立。仅本地交付 APK，推送本轮文档与日志，不上传 APK、不发布 GitHub Release、不安装用户设备；保留原有本地修改。

## 2026-11-08 画布打开黑屏闪烁修复合并与推送

- 用户要求「合并，推送远端」：将 `worktree-canvas-open-flash`（`321b783f`：打开画布时在主菜单仍在下层的情况下隐藏编辑窗格直至 GL 首帧上屏、最多 600 ms；新 Surface 纸面颜色覆盖；无尺寸帧清屏）以 `--no-ff` 合入本地 `master`，保留原分支；合并前 `master` 为分支基线 `3a03df99`（test3 模拟器冒烟测试记录，一并推送），远端无新提交。依据仅为编译与全量 2843 项 JVM；用户选择不先做模拟器录屏，修复效果、夜间模式表现与目标设备均未验证。仅限本次推送，不包含打包 APK、安装或 GitHub Release。

- 用户再次要求拉取更新并打包独立测试 APK，不覆盖正式版，自动推送打包日志。本轮快进至 `711470e8`，交付主线 `com.xnotes.movinkpad.branchtest.master` / versionCode 4，沿用原签名；已有 test3 更新为 test4，正式版独立。仅本地交付 APK，推送文档与日志，不上传 APK、不发布 GitHub Release、不安装用户设备。

## 2026-11-08 Release 98 真机验收、画布闪烁修复合并与推送

- 用户要求「合并至主分支并推送远端」：将 `worktree-device-acceptance-release98`（`476725f7` Release 98 真机验收记录、`b1991440` 画布闪烁调研、`1e7a8df7` 图层侧栏覆盖画布与图层增量更新）以 `--no-ff` 合入本地 `master` 并推送 `origin/master`，保留原分支。合并前远端新增 `60d477b3`（test4 打包记录，仅文档），已先合入该分支，无冲突。依据：编译与全量 2849 项 JVM 通过，仪器测试源码编译通过；模拟器、仪器测试与目标设备未运行，闪烁修复效果待真机验证。仅限本次合并与推送，不包含打包 APK、安装或 GitHub Release。

## 2026-11-08 导图分支同步新渲染基线

- 用户恢复导图与文件关系网络开发，并明确选择「授权同步该 master 基线」：只将 master54f05b0f 同步至 codex/mind-map，含主线已有 AI/画布更新；保留原分支，不向主线合并。四处冲突保留两侧功能，独立复核与源码编译/2964项JVM通过。Android仪器及真机未运行。
- 此授权不包含打包、安装、推送或发布；不顺延为合并其他功能分支的授权。实际接口和验证见 archive/mind-map-rendering-resume-2026-11-08.md。

## 2026-11-10 导图两轮审核修复与本地合并

- 用户通过本轮任务明确授权：先在 `codex/mind-map` 引入 `27f5a8e8`、`2f51718f` 的审核记录，逐项修复 A1–A10、B1–B6，运行测试并本地提交；再把本地 `master` 同步到导图分支，保留主线画布修复，验证后用 `--no-ff` 合并到本地 `master`。
- 保留 `codex/mind-map` 与 `worktree-mind-map-review`，保留已有修改。不授权推送、新建远端分支、修改 Git 配置、打包 APK、安装设备或发布 Release；其他历史授权不顺延。
- 实际修复、性能数据、合并与平台验收边界见 [逐项修复记录](archive/mind-map-merge-fixes-2026-11-10.md)。

- 本轮已执行：主线同步 `e1c23614`、本地 master 合并 `7044e1b2`；395 套件 3990 项 JVM 全通过、Android 仪器源码编译通过。仅文档补齐实际结果，未打包、安装、推送或发布，原分支保留。

## 2026-11-10：精简接手工作树

用户在原树因其他聊天归属无法绑定后明确要求“在这个工作树基础上新建工作树继续”。已通过 create_worktree 从原 codex/mind-map 的 63371f5d13ca4d7457249d468c315db59cc69b5c 创建 mind-map-continue，并创建本地分支 codex/mind-map-continue。授权实现、相关编译/测试、文档、本地提交；未授权 APK、安装、推送、合并或发布。原树未改动。

## 2026-11-10：在区域续作树基础上新建原文续作树

用户明确要求“那你在这个工作树基础上新建工作树继续”。通过create_worktree从mind-map-region-continue的实际HEAD579e5f54a25579ca8dfb5465f8a80e1a24c52272创建mind-map-original-pdf，使用本地分支codex/mind-map-original-pdf。两份未提交阶段计划逐字节核对复制，原工作树及其改动原样保留。授权范围沿用实现、相关编译/测试、文档与本地提交；不包含APK、安装、推送、合并或发布。

## 2026-11-10：在原文网络工作树基础上新建范围编辑续作树

- 用户明确要求“在这个工作树基础上新建工作树继续”。以 `mind-map-original-network/xnotes` 的实际提交 `8254f3b751db1a7e15f557c1dd3ea0115ae921ed` 新建托管工作树 `mind-map-source-target/xnotes`，本地分支 `codex/mind-map-source-target`。28个未提交文件及已有验证记录完整复制，逐文件SHA-256、模式与Git差异清单一致；原工作树保留不改，续作只在新树。此授权仅创建本次工作树，继续既有实现／编译测试／文档／本地提交边界，不扩展为打包、安装、推送、合并或发布。

## 2026-11-10：在双文件打开工作树基础上新建混合持久化续作树

- 用户明确要求“那你在这个工作树基础上新建工作树继续”。通过 create_worktree 从 `mind-map-pair-open/xnotes` 的干净提交 `d706ebd1104e34005bcb45f444243429f8551557` 创建并绑定 `mind-map-mixed-persistence/xnotes`，本地分支 `codex/mind-map-mixed-persistence`。上一阶段87份原始验证文件复制至新树忽略 tmp，逐文件 SHA 相同；原工作树保持干净，不归档、不改动。继续既有实现、相关编译／测试、文档与本地提交；不授权打包、安装、推送、合并或发布。

## 2026-11-10 已提交导图进展本地合并

- 用户明确要求「先把目前进展合并到主分支」。将已提交至 `c97f58f9` 的续作进展，以 `--no-ff` 合入本地 `master`（合并前 `ef6ffa29`）；保留两侧后续修复、原分支和工作树。未提交冷恢复草稿保持原样、不合入，持续开发仍暂停。
- 本轮只含合并所需兼容修复、相关验证与本地提交。有效验证为480套4567唯一JVM用例全过（完整运行后仅整套替换已修等待夹具的12例），主代码和Android仪器源码编译通过；Android实际仪器和真机未运行。详见 [合并记录](archive/mind-map-progress-merge-2026-11-10.md)。不包含推送、新建远端分支、修改Git配置、打包APK、设备安装或Release；历史授权不顺延。

- 用户再次要求拉取更新并打包独立测试 APK，不覆盖正式版，自动推送打包日志。本轮快进至 `fdc1f0fe`，交付 `com.xnotes.movinkpad.branchtest.master` / versionCode 5，沿用原签名；已有 test4 更新为 test5，正式版独立。仅本地交付 APK，推送本轮文档与日志，不上传 APK、不发布 GitHub Release、不安装用户设备。

## 2026-11-10 冷恢复开发树同步主线并继续

- 用户要求「我修复了一些问题，你从主分支拉取一下更新，然后继续」。保留当前未提交草稿快照后，把本地 master `8d12bacf` 及实际拉取的 origin/master `8ee33799` 同步到 `codex/mind-map-cold-restore`；前者包含主线保存／来源登记／选择器等修复，后者仅为 test5 文档与日志更新。保留两侧历史，不修改主分支已有工作。
- 授权继续既有实现、相关编译／测试、文档及本地提交；本轮不推送、不新建远端分支、不改Git配置、不打包APK、不安装或发布。原先暂停不再阻止本次明确要求的继续；完整目标仍未完成。

## 2026-11-10 Release 98 之后审核修复本地合并

- 用户先要求审核本地 `master` 在 Release 98 之后的新提交，再要求用 Opus 子代理负责翻译与文档整理并修复审核发现的问题，最后明确要求「合并进主分支」。审核与修复在工作树分支 `worktree-review-fixes-release98`（基线 `8d12bacf`）完成并本地提交 `e402ae3f`、`91deaa64`，以 `--no-ff` 合入本地 `master` 为 `ea2a56a7`；分支与工作树保留。
- 本轮验证为 481 套件 4574 项 JVM 单元测试全过、Android 测试源码编译通过；模拟器与目标设备未运行。详见 [审核与修复记录](process/review-fixes-release98-2026-11-10.md)。不包含推送、新建远端分支、修改 Git 配置、打包 APK、设备安装或 Release；历史授权不顺延。

## 2026-11-10 最新本地主线再次同步

- 用户进一步明确「现在本地master应该已经更新了，拉取然后继续」。本次同步本地master `9cecd51b`（含 `e402ae3f`、`91deaa64` 的修复与文档整理）到冷恢复开发分支，保留已完成布局记录组件及其本地提交；不修改主分支，不继承此前打包或推送授权。
- 同步后的程序、单元及Android测试源码编译通过，InitialViewTest／ViewStateStoreTest／WorkspaceTreeVersionHostTest相关14项全过；布局记录组件7文件逐SHA未变，复用已有39项证据，不重新运行未变组件。Android实际仪器和设备未运行。

## 2026-11-10：剩余计划与全部当前进展本地合并授权

- 用户明确要求「接下来还有哪些工作，你把计划写好，然后把这些全部合并进主分支」。本次授权整理原14组的剩余工作计划，把当前开发分支已提交和未提交的本轮相关进展，在必要修复、相关验证和合并前审核后全部合入本地 `master`；保留开发分支与工作树。
- 这不是要求在合并前完成全部后续功能，也不把计划项写成已实现。本次仅进行合并所需收尾，不扩展为 APK、安装、推送、新建远端分支、修改 Git 配置或 Release。原先暂停不阻止本次明确授权的计划与合并工作；完整后续开发是否继续仍以之后用户要求为准。
- 已执行：本地主线由 `9cecd51b` 以 `--no-ff` 合入开发分支 `e9a48daa`，合并提交 `0c1682c7a8076c0a3261bf26e60907d748f529dd`，源码集成 `f3890bbb` 及其前置进展全部纳入。最终507套4750唯一主机用例全过，主／unit／Android测试源码实际编译及独立源码／证据审通过。保留开发分支与工作树；未打包、安装、推送或发布。详见[本次记录](archive/mind-map-cold-progress-merge-2026-11-10.md)与[剩余计划](archive/mind-map-next-plan-2026-11-10.md)。

## 2026-11-11：当前主线推送授权

- 用户明确要求「先推送远端」。本次将当前本地 `master`（功能与计划基线 `860f7614`，含此前已合入的导图进展、冷恢复及结构修复）和本条授权记录推送至 `origin/master`；推送前读取远端最新状态，使用普通快进推送，保留现有历史。
- 此次仅授权推送当前主线，不包含APK打包、设备安装或Release。验证沿用已记录的源码/主机结果；Android运行时及MovinkPad真机仍待验，详见[当前计划](archive/mind-map-next-plan-2026-11-11.md)和[结构修复验证](process/architecture-refactor-2026-11-11.md)。

## 2026-11-11 主线独立测试包与日志推送

- 用户要求拉取更新并打包测试 APK，不覆盖正式版，自动推送打包日志。本轮快进到 `c1d6d5a5`，交付 `com.xnotes.movinkpad.branchtest.master` / versionCode 6，沿用原签名；已有 test5 更新为 test6，正式版独立。仅本地交付 APK、推送记录和日志，不上传 APK、不发布 GitHub Release、不安装用户设备；保留已有修改。

## 2026-11-11 导图入口与文件身份修复推送

- 用户明确要求「直接推送到远端」。本次授权将本地 `master` 的修复提交 `0d6e3765` 及本条授权记录普通快进推送至 `origin/master`，保留远端历史。
- 主体修复 4,783 项 JVM 回归通过，审查补充 14 项定向回归通过，Android 测试源码编译通过；实际 Android 运行与目标设备待验。详见[修复记录](archive/presentation-file-identity-fix-2026-11-11.md)。本次不打包、安装或发布 Release。

## 2026-11-11 主线 test7 快速打包与日志推送

- 用户明确要求拉取更新、快速打包独立测试 APK、不覆盖正式版并自动推送打包日志。本轮源码 `e4739bd6`，包名 `com.xnotes.movinkpad.branchtest.master` / code 7；仅本地 APK、推送记录与日志，不发布 Release、不安装用户设备。保留原有本地修改，验证范围与未执行项见 [test7 记录](test-builds/master-test7-2026-11-11.md)。

## 2026-11-11 test7 模拟器实际流程测试

- 用户提供 `XNotes-master-e4739bd6-test7-arm64.apk`，明确要求进行模拟器测试，重点检查思维导图。本次在本机 API 32 ARM64 模拟器安装该原始 APK 并创建测试数据；未安装真机、未重新打包、未推送、未发布。测试记录和关键截图本地提交，见[实际流程测试](test-builds/master-test7-map-emulator-2026-11-11.md)。

## 2026-11-11 导图并行修复与本地合并

- 用户要求 Claude Opus 5.5 多代理各用独立 worktree 修复，由主代理编写测试、最终审查并合并。三个工作树按生命周期、手写界面、混合保存分工，保留原分支；本次只本地合并到 master，不推送。
- 用户随后明确「不要本地打包apk」。尚未产生 APK 的 assemble 已停止，后续仅执行源码编译、JVM 测试和 Android 测试源码编译，不生成/安装新 APK、不发布。修复后的模拟器与真机验收未执行，见[修复记录](archive/mind-map-usability-repair-2026-11-11.md)。

## 2026-11-11 导图可用性修复推送

- 用户明确要求「推送遠端」，本次将本地 master 的导图修复合并提交 `cee0786b`、测试与验收记录及本条授权记录普通快进推送到 origin/master；保留开发分支，不强制推送。
- 704 项定向 JVM 测试范围最终无未解决失败，Android 测试源码编译通过；修复后的 Android 运行与目标真机仍待验证。沿用本轮禁止本地打包 APK 的边界，不打包、不安装、不发布 Release。

## 2026-11-11 test8 快速打包与日志推送

- 用户明确要求拉取更新、快速打包独立测试版并自动推送日志；本轮源码 `6eb71cf9`，code 8，不覆盖正式版，不发布 Release，不安装用户设备。见 [记录](test-builds/master-test8-2026-11-11.md)。

## 2026-11-11 test8 模拟器验证与后续修复

- 用户要求拉取远端打包记录，使用提供的 test8 APK 进行模拟器验证，并调整原 PDF 原件库为首页/AI 同级面板。本次快进拉取 `6919bf01`，在 API 32 ARM64 模拟器覆盖安装并实测，保留崩溃与保存失败证据。
- 沿用明确禁止本地打包 APK 的边界；不推送、不安装真机、不发布。延续独立 worktree 的 Claude Opus 5.5 实施和主代理测试、审查、本地合并分工；测试结束恢复模拟器显示参数并关闭模拟器。

## 2026-11-11 导图菜单与侧栏修复推送

- 用户明确要求「推送到远端」，授权将本轮已合并的主线修复及验证记录推送至 `origin/master`；实现与验证提交为 `08c1f211`。
- 推送前已通过 716 项集成 JVM 回归及 Android 测试源码编译。新版 APK 的模拟器运行与 MovinkPad 真机验收仍未完成。
- 本次仅推送，不打包 APK、不安装、不发布 Release；保留开发分支。

## 2026-11-11 test9 打包与日志推送

- 用户要求拉取更新、打包独立测试 APK 并自动推送日志。源码 `d15fa5c0`，code 9；不覆盖正式版，不发布 Release，不安装用户设备，保留本地修改。见 [记录](test-builds/master-test9-2026-11-11.md)。

## 2026-11-12 导图停靠与交互改进推送

- 用户明确要求「推送远端」，授权将导图停靠面板、手绘工具、节点拖动与就近返回改进 `360f1a38` 及本条记录推送至 `origin/master`。
- 推送前读取远端，合并仅含 test9 打包文档与日志的 `c85eaac5`，保留双方提交历史；功能源码不变，复用[交互改进验证](archive/mind-map-dock-interaction-2026-11-11.md)，不重复运行已通过的测试。
- 本次仅合并远端文档并普通推送，不打包 APK、不安装、不发布 Release；Android 实际运行与 MovinkPad 真机验收仍待完成。

## 2026-11-12 test10 打包与日志推送

- 用户要求拉取更新、打包独立测试 APK 并自动推送日志。源码 `e1892977`，code 10；不覆盖正式版，不发布 Release，不安装用户设备，保留本地修改。见 [记录](test-builds/master-test10-2026-11-12.md)。

## 2026-11-20 上游合并与 test11 打包

- 用户要求合并上游 XNotes 新提交（可用 GPT 子代理处理具体改动）；上游 PDF 写回功能按用户选择「合并代码但不启用」。合并提交 `4a0f3b19` 已本地快进至 `master`，未推送。见 [合并记录](process/upstream-merge-2026-11-20.md)。
- 用户要求为合并结果打包测试 APK，并提供原调试签名密钥。源码 `4a0f3b19`，code 11；不覆盖正式版，不安装、不推送、不发布 Release。见 [记录](test-builds/master-test11-2026-11-20.md)。

## 2026-11-21 test12 打包与设备安装

- 用户连接 MovinkPad 要求调试当前应用，随后回复「测试」选择打包当前 `master` 并上机测试。源码 `33386908`，code 12；仅覆盖安装 `com.xnotes.movinkpad.branchtest.master`，不动正式版，不推送、不发布 Release。见 [记录](test-builds/master-test12-2026-11-21.md)。

## 2026-11-22 导图 v2 test1 打包与设备安装

- 用户要求「打包到连接的movinkpad上，进行一下真机测试」。源码 `32d6dc53`（`mindmap-v2`），新测试包 `com.xnotes.movinkpad.branchtest.mindmapv2` code 1，全新安装到连接的 MovinkPad；不动正式版和其他测试包，不推送、不发布 Release。见 [记录](test-builds/mindmapv2-test1-2026-11-22.md)。

## 2026-11-22 导图 v2 分支推送

- 用户要求「先提交并推送」。授权将本地分支 `mindmap-v2`（画布导图 v2、来源、删除旧导图及文档）推送为新的远端分支 `origin/mindmap-v2`；不合并到 `master`，不打包、安装或发布 Release。推送前 JVM 测试 4,221 项全部通过，仪器测试与 Release Kotlin 编译通过；真机验收待完成。

## 2026-11-22 撤销导图 v2 远端分支并合入主线

- 用户随后要求「撤销提交，合并进主分支再提交」，并选择：删除远端分支 `origin/mindmap-v2`，以合并提交（保留历史）将 `mindmap-v2` 合入 `master`，再推送 `origin/master`。本地 `mindmap-v2` 按约定保留。合并树与已验证的 `mindmap-v2` 完全一致（JVM 4,221 项通过，仪器测试与 Release Kotlin 编译通过），不重复运行。不打包、安装或发布 Release；真机验收待完成。上一条「不合并到 master」的边界由本条取代。

## 2026-11-22 导图 v2 test2 打包与设备安装

- 用户连接 MovinkPad 后要求「开始调试吧，我连上了」。源码 `c448605d`（`master`），测试包 `com.xnotes.movinkpad.branchtest.mindmapv2` code 2，覆盖安装 test1；经用户同意在设备 `Download/XNotes-mapv2-test` 新建测试文件夹存放测试画布与笔记。不动正式版和其他测试包，不推送、不发布 Release。见 [记录](test-builds/mindmapv2-test2-2026-11-22.md)。

## 2026-11-22 导图 v2 test3 打包、设备安装与仪器测试

- 用户要求「来吧，开始调试，你知道要测试哪些功能吧」，即复验 test2 发现 2、3、5 的修复。源码 `3b347dbd`（`mindmap-v2`），测试包 `com.xnotes.movinkpad.branchtest.mindmapv2` code 3，`adb install -r` 覆盖 test2；另安装同包测试 APK（`.mindmapv2.test`）并以 `am instrument` 运行单个存储仪器测试，不卸载应用、不清数据。测试文件放在 `Download/XNotes-mapv2-test`，另新建 `Download/XNotes-mapv2-alt` 用于重现。不动正式版和其他测试包，不推送、不发布 Release。见 [记录](test-builds/mindmapv2-test3-2026-11-22.md)。

## 2026-11-22 导图 v2 修复合入主线

- 用户要求「合并进去吧」：将 `mindmap-v2`（`94c94093`：长按画布空白处弹菜单、来源面板放节点旁、同一文件两个 URI 合并登记（登记表 v4）、未保存提示显示画布名、test2／test3 记录）以非快进合并入本地 `master`。合并后全部 JVM 测试 4,238 项通过（0 失败）；同文件仪器测试沿用 test3 在目标设备的通过结果，合并后未重跑。保留 `mindmap-v2` 与 `fix-same-file-locations` 分支。仅本地合并，不推送、不打包、不发布 Release。

## 2026-11-22 AI 与截图改进测试包（test13 / test14）及正式版 Release 99 打包

- 用户要求「真机测试」并确认打包安装 `master test13`：基于 `6667ae01` 构建 `com.xnotes.movinkpad.branchtest.master` code 13（`0.9.10-test-master-13`）并覆盖安装至已连接的 MovinkPad Pro 14（`Wacom DTHA140`）；不动正式版，不推送、不发布 Release。
- 用户基于真机反馈要求调整收起悬浮窗顶部 AI 图标高亮、推理强度单行胶囊滑条及 DeepSeek/Qwen 默认仅开关档位，随后要求「打包并安装到平板上」：基于 `bb4fd8cc` 构建 `com.xnotes.movinkpad.branchtest.master` code 14（`0.9.10-test-master-14`）并覆盖安装至 MovinkPad Pro 14；不动正式版，不推送、不发布 Release。
- 用户随后确认「合并到主分支并打包到正式版吧，我觉得现在这样可以用了」：改动已在本地 `master`，将 `versionCode` 递增至 99（`2591a0ae`），本地构建正式覆盖更新 APK `build/xnotes/XNotes-0.9.10-movinkpad-release99-arm64.apk`（`com.xnotes.movinkpad` / `0.9.10` / code 99，沿用历史签名、R8 与资源压缩、关闭 debuggable），全量 Release JVM 测试 4,271 项通过。仅本地交付与提交记录，不推送、不安装正式版到设备、不发布 GitHub Release。见 [Release 99 记录](releases/release99-2026-11-22.md)。
- 用户随后明确要求「安装正式版到平板」：已通过 `adb -s 6el21u1000425 install -r` 将 `XNotes-0.9.10-movinkpad-release99-arm64.apk` 安装到已连接的 MovinkPad Pro 14（`Wacom DTHA140` / Android 15），并确认设备已安装 `com.xnotes.movinkpad` `0.9.10` / `versionCode=99`。不推送、不发布 GitHub Release。

## 2026-11-23 保存简化合入主线并推送

- 用户要求「合并到主分支并把所有改动推送远端」：将 `save-slim`（`a0f6beb6` 测试与约定、`143ea62f` 实现：文件保存是唯一完整编码，恢复备份复用、复制已核实的干净文件或等待已绑定保存；被超越的检查点静默重试，仅实际写入失败提示）以非快进合并入 `master`。合并时 `master` 未前移，合并树与已验证分支相同：全量 JVM `testDebugUnitTest` 通过，收尾修改后定向回归 127 项通过；仪器测试仅编译，真机未验证。同时提交此前未提交的 test13／test14 构建日志（已替换本机路径为 `<仓库根>`、清理行尾空白）。推送 `origin/master`（含此前尚未推送的本地提交）；保留本地 `save-slim` 分支，不新建远端分支，不打包、安装或发布 Release。见 [记录](storage/save-slim-2026-11-22.md)。

## 2026-11-23 正式版 Release 100 打包与安装

- 用户要求「打包一个正式版我体验一下」，随后「直接安装到机器上」：基于 `e3fbca08`（`0.9.11` / code 100，含保存简化）构建正式 ARM64 APK，Release JVM 4,307 项通过，验签与历史证书一致，`adb -s 6el21u1000425 install -r` 覆盖安装到 MovinkPad Pro 14。不推送、不发布 GitHub Release。见 [Release 100 记录](releases/release100-2026-11-23.md)。

## 2026-11-23 恢复记录简化合入主线与 Release 101 打包

- 用户选择选项 1「合并到 master 并打包正式版」：将 `pause-only-recovery`（`dcc81887` 测试与约定、`4e040bbe` 实现）以非快进合并入本地 `master`（`7106cf06`），版本提高至 `0.9.12` / code 101（`e6b67ecd`），构建正式 ARM64 APK，Release JVM 4,303 项通过。安装命令被权限检查拦截，未安装，待用户明确要求。不推送、不发布 GitHub Release。见 [Release 101 记录](releases/release101-2026-11-23.md)。
- 用户随后要求「安装」：已通过 `adb -s 6el21u1000425 install -r` 将 Release 101 覆盖安装到 MovinkPad Pro 14，设备确认 `com.xnotes.movinkpad` `0.9.12` / `versionCode=101`。不推送、不发布 GitHub Release。

## 2026-11-23 发布 0.9.9beta

- 用户要求「推送到远端并发布 release，不要写这是 release101，以后 release 都只写 0.9.8 这样的版本号，这一点写进项目文档；把这次发布写成 0.9.9beta」：versionName 改为 `0.9.9beta`（versionCode 102），重新构建并核验 APK，AGENTS.md 增加版本号命名规则，README 改为指向本次发布；推送 `origin/master`，发布 GitHub 预发布版 `v0.9.9beta`（附 APK 与 SHA256SUMS.txt）。未安装到设备。见 [发布记录](releases/release-0.9.9beta-2026-11-23.md)。
- 用户随后要求安装包文件名去掉「movinkpad」：发布附件改为 `XNotes-0.9.9beta-arm64.apk`（字节不变）并更新 SHA256SUMS.txt 与发布说明；AGENTS.md 的文件名规则同步。包名不变。

## 2026-11-23 文案审核与文档整理推送

- 用户要求「推送远端」：将本地 `master` 上的三个提交推送到 `origin/master`，即提交信息规则（`3517099e`）、界面文案修改（`f64d0d1c`）和文档整理（`7e11ef26`），连同本条记录。不打包、不安装、不发布 GitHub Release。

## 2026-11-24 同步上游 0.9.11

- 用户要求「同步原 fork 仓库」：将上游 `shardulvs/xnotes-android` 的 `96357d87`（0.9.11，自 `27e83a07` 起 74 个提交）合入 `master` 并推送 `origin/master`。工具栏的翻页、缩放、视图、样式改为各文档栏末尾的设置面板；夜间模式下 PDF 默认不反色（PDF 属于内容）。不打包、不安装、不发布 GitHub Release。

## 2026-11-24 iPad 文件库 S3 的 Android Debug 构建验收

- 本轮授权在共享模块与 iPad 模拟器测试后运行 `:app:assembleDebug`，用于核对共享代码在 Android ARM64 应用中的集成。交付范围为本地代码提交。见 [S3 实现记录](process/ipados-home-h2-contracts-2026-11-24.md#s3-实现记录)。

## 2026-11-24 iPadOS 首页 S4 本地构建

- 按 [S4 验收要求](process/ipados-home-h3-contracts-2026-11-24.md) 执行一次本地 `:app:assembleDebug`，用于验证共享新建笔记和模板库接入 Android 后的构建。
## 2026-11-24 图层切换提速

- 用户要求解决图层切换卡顿并「按那样的分工」开始；放行范围选「推送加打包，不发版」：合并 `perf/layer-switch` 到 `master` 并推送 `origin/master`，打包主线测试版 `com.xnotes.movinkpad.branchtest.master`。不安装到用户设备（当时未连接）、不改动正式版、不发布 GitHub Release。
- 用户随后要求「安装到设备上，覆盖更新」：test15 覆盖安装到 MovinkPad Pro 14 上的主线测试版（原 test14 / code 14），正式版未动。
- 用户反馈点选仍卡并要求去掉双击改名；修复后 test16 覆盖安装到 MovinkPad（原 test15）。本次未推送。
- 用户随后要求「推送到主分支吧」：将 test15 安装记录、点选修复（`68428def`）、test16 记录连同本条推送到 `origin/master`。
- 用户随后要求「打包正式版我用用」，版本名定为 `0.9.9beta2`：本地打包 `com.xnotes.movinkpad` code 103 并覆盖安装到 MovinkPad。不推送、不发布 GitHub Release。

## 2026-11-26 拆除事务存储合入主线并推送

- 用户要求「直接拆掉吧，你指定计划，然后交给gpt6.2astra去做就好」：将 `t3/remove-transaction-storage`（`478c1457`：拆除重型事务存储、版本见证与恢复预览，恢复单遍流式打开、`PdfResources` 零重复全量哈希与分页笔记 `ZipTail` 原地尾部快存）快进合入本地 `master`，并提交主代理复核修正与文档（`987e2480`）。全量 Debug JVM／Robolectric 测试 379 套件 3,879 项通过、仪器测试源码编译通过；保留本地 `t3/remove-transaction-storage` 分支，真机待验。见 [记录](storage/direct-storage-2026-11-26.md)。
- 用户随后要求「推送到远端」：将本地 `master`（含此前未推送的 `0.9.9beta2` 本地打包记录 `97b07d01`、`e1245252`，以及本轮 `478c1457`、`987e2480` 与本条记录）推送到 `origin/master`；不新建远端分支，不打包 APK、不安装、不发布 GitHub Release。

## 2026-11-26 Zotero 文献库

- 用户要求「自己打包一个测试版给我看看」：打包 Zotero 测试版 test1（`com.xnotes.movinkpad.branchtest.zotero`，源码 `d8bf02f9`）。未安装、未推送、未发布，正式版未动。
- 用户随后要求「装上去」：test1 新安装到 MovinkPad Pro 14，正式版与其他测试版未动。未推送。
- 用户要求「打包并覆盖」：test2（分类侧栏与按分类存放，源码 `686386cc`）覆盖安装到 MovinkPad（原 test1）。未推送。
- 用户要求「推送到远端并合并到主分支」：推送 `t3/zotero-document-integration` 到远端，合入 `origin/master`（解决与拆除事务存储的冲突：侧栏去掉已删除的「恢复资料」、保留 Zotero）后合并到 `master` 并推送 `origin/master`。不打包、不发布 GitHub Release；保留功能分支。

## 2026-11-26 导图节点手动调整大小

- 用户要求「推送到远端并合并进主分支」：将 `t3/mind-map-node-resize-bounds`（接口与测试、实现两个提交，已接到最新 `master` 上，JVM 3,936 项通过、仪器测试编译通过）快进合并入 `master`，推送 `origin/master` 与同名远端分支。不打包、不安装、不发布 GitHub Release；书写中的实时裁切与拖角手感待真机确认。

## 2026-11-26 主分支正式版 0.9.9beta3

- 用户要求「打包最新版并覆盖更新到平板上」。基于主分支 `22942eec` 将正式版递增至 `0.9.9beta3`（versionCode 104），沿用原签名构建 ARM64 Release APK。已核验包名、签名、ABI 和 16 KiB 对齐，并通过 ADB 在 MovinkPad Pro 14 上覆盖更新原 `0.9.9beta2`（103）。安装后系统报告新版本，首次安装时间保持一致。本轮仅本地打包和安装。

## 2026-11-27 导图节点整框书写与实时裁切

- 用户要求「推送吧」：将本地 `master` 推送到 `origin/master`，包括本轮 `0b53a9a7`（节点整个框可书写、书写中实时裁切；JVM 3,940 项通过、仪器测试源码编译通过）、此前已在本地 `master` 上的 `d0f11302`（0.9.9beta3 版本准备）与本条记录。不新建远端分支，不打包、不安装、不发布 GitHub Release；前缓冲实时裁切待真机确认。

## 2026-11-27 iPad 移植合入主线与 test17 安装

- 用户同意 iPad 存储验收后把 `ipados` 合入本地 `master`（`76dac7d0`），并要求合并后打包安卓版、安装到平板测试：打包 `com.xnotes.movinkpad.branchtest.master` code 17 并安装到 MovinkPad Pro 14。不推送、不发布 GitHub Release。
- 用户试用 test17 后回复「应该没问题，你推送吧」：将本地 `master`（含 iPad 移植合并、test17 记录与本条）推送到 `origin/master`。不推送 `ipados` 等其他分支，不发布 GitHub Release。

## 2026-11-27 发布 0.9.9beta4

- 用户要求「推送打包，安装到平板上并发布 beta4 release，release 文案让 neon 写一份先」：版本提高至 `0.9.9beta4`（versionCode 105，源码 `8ae3fe3b`），构建正式 ARM64 APK 并核验，覆盖安装到 MovinkPad Pro 14（原 0.9.9beta3），推送 `origin/master`，发布 GitHub 预发布版 `v0.9.9beta4`（附 APK 与 SHA256SUMS.txt，说明由 Gemini 4 Neon 撰写）。见 [发布记录](releases/release-0.9.9beta4-2026-11-27.md)。

## 2026-11-27 页面跳转与页码显示同步：推送与 test18 打包

- 用户要求「推送远端并打包，我看看」并记录打包耗时：基于 `3226e723` 在隔离工作树打包主线测试版 `com.xnotes.movinkpad.branchtest.master`（code 18，Release 签名与 16 KiB 对齐核验通过），记录 `--profile` 耗时拆解，并将本地 `master`（含 `6b8f6d0c`、`3226e723` 与本轮构建记录）推送到 `origin/master`。未安装到设备，不改动正式版，不发布 GitHub Release。见 [构建记录](test-builds/master-test18-2026-11-27.md)。
- 用户随后要求「安装到平板上」：将 test18（`com.xnotes.movinkpad.branchtest.master`，code 18）覆盖安装到 MovinkPad Pro 14（原 test17 / code 17，首次安装时间不变），正式版未动。本次仅本地记录，未再推送。
- 用户指出页面跳转子页上下分段顺序相反且「设当前页为正文第 1 页」不够像按钮，修复（`55295c50`）后要求「打debug包装上去，名字也不要用xnote，改成xnote-test吧」：在隔离工作树构建 Debug ARM64 包 `com.xnotes.movinkpad.branchtest.master`（code 19，应用名 `xnote-test`，沿用历史签名与 16 KiB 对齐核验通过，构建耗时 50 秒），并覆盖安装到 MovinkPad Pro 14（原 test18 / code 18，首次安装时间不变），正式版未动。本次未推送、未发布。
- 用户随后要求「推送吧」：将本地 `master`（含 test18 安装记录 `92ab39fa`、左右顺序与按钮修正 `55295c50`、test19 安装记录 `fcd3f334` 及本条记录）推送到 `origin/master`。不新建远端分支，不打包、不安装、不发布 GitHub Release。

## 2026-12-12 test25 至 test27 安装

- test25、test26 打包并覆盖安装到 MovinkPad Pro 14 时，用户只要求了修改，没有要求安装，属未经授权的操作；已向用户说明。正式版未动，未推送、未发布。
- test27 征询后用户回复「装」：打包 `com.xnotes.movinkpad.branchtest.master`（code 27，源码 `a0d1565a`）并覆盖安装。不推送、不发布 GitHub Release。见 [构建记录](test-builds/master-test27-2026-12-12.md)。
- 用户随后要求「先提交更改到远端」：将本地 `master`（含上游 0.9.12、0.9.13 合并、标签页与工具栏改动、test20 至 test27 记录及本条）推送到 `origin/master`。不新建远端分支，不打包、不安装、不发布 GitHub Release。

## 2026-12-12 DOCX 批注合入主线

- 用户要求「合并进主线」，将 `ap/docx-import-support`（`578869c0`）合入本地 `master`，保留功能分支。上游 PR #624 保持关闭。未推送、打包、安装或发布。

## 2026-12-12 推送主线并安装 test28

- 用户要求「把主线更改推送到远端，并打包一个测试版安装到连接的平板上」：基于 `f36007bf`（含 DOCX 离线导入批注合并 `0fc8c2c1` 与 PDF／分页笔记擦除后前缓冲修复 `f36007bf`）在隔离工作树构建 Debug ARM64 测试包 `com.xnotes.movinkpad.branchtest.master`（code 28，应用名 `xnote-test`，沿用历史签名与 16 KiB 对齐核验通过），通过 `adb -s 6el21u1000425 install -r` 覆盖安装到 MovinkPad Pro 14（原 test27 / code 27，首次安装时间不变，正式版 code 105 未动）；记录本轮构建与授权后推送本地 `master` 至 `origin/master`。不新建远端分支，不改动正式版，不发布 GitHub Release。见 [构建记录](test-builds/master-test28-2026-12-12.md)。

## 2026-12-12 本地正式版 0.9.14beta1 打包

- 用户要求「我觉得可以打包一个正式版了，然后你总结一下和上次正式版比，多了哪些功能」，并选定版本号为 `0.9.14beta1`：将正式版递增至 `0.9.14beta1`（`versionCode=106`），清理 `lintVitalRelease` 检出的 5 条未使用中文 `material_*` 翻译（`86abea02`），在隔离工作树构建 ARM64 Release APK `build/xnotes/XNotes-0.9.14beta1-arm64.apk`（`com.xnotes.movinkpad`，R8 与资源压缩、关闭 debuggable、沿用历史签名、16 KiB 对齐通过），`:app` 4,124 项与 `:shared` 2,737 项 Release JVM 单元测试全部通过。仅本地交付与提交记录，未安装到设备、未推送远端、未发布 GitHub Release。见 [打包记录](releases/release-0.9.14beta1-2026-12-12.md)。
- 用户随后要求「安装到平板」：已通过 `adb -s 6el21u1000425 install -r` 将 `XNotes-0.9.14beta1-arm64.apk` 覆盖安装到 MovinkPad Pro 14（原 `0.9.9beta4` / code 105，首次安装时间 `2026-10-30 16:39:54` 保持不变，测试版 code 28 未动）。未推送、未发布 GitHub Release。
