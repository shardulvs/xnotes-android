# 开发概览与文档索引

本仓库基于 [XNotes Android](https://github.com/shardulvs/xnotes-android)（起点提交 `26f42b29`，0.9.6）扩展开发并定期合入上游更新，保留上游 MIT 许可证、署名与第三方声明，面向 Android 平板（ARM64）与 iPadOS（iPad）。与上游的主要差异包括：通用手写笔按键录入与绑定、图层、画布内思维导图、双窗格与标签页、可选 AI 与 Zotero 文库、文档身份登记与单份 PDF 管理、黑白灰阶界面及 iPadOS KMP 移植。

`docs/` 只保留长期有效的架构设计、文件格式、硬件实测与核心根因文档，以及单份版本汇总表。面向用户的说明见 [README](../README.md)，长期协作规则见 [AGENTS.md](../AGENTS.md)。

常规修复、测试包构建、分支合并与单次授权不再单独建档或保留构建日志，需要追溯时查阅 Git 历史。模拟器和 JVM 测试结果不代表目标设备上的表现；真机验收在各记录中单独标注。

## 版本与验收

- [版本与真机验收汇总](releases.md)：正式版／预发布版版本号、`versionCode`、源码提交与真机验收基线。

## 手写笔（`pen/`）

- [Wacom Android 手写笔真机输入日志分析](pen/pen-input-analysis-2026-10-30.md)
- [Pro Pen 3 按钮位映射](pen/pro-pen-3-button-mapping-2026-10-30.md)
- [通用手写笔按键录入](pen/recordable-pen-shortcuts-2026-11-05.md)

## 思维导图（`mind-map/`）

- [思维导图 v2：整体框架与界面设计](mind-map/mind-map-v2-design-2026-11-21.md)
- [画布内思维导图 v2 文件格式](mind-map/mind-map-v2-format-2026-11-21.md)

## 存储与 Zotero（`storage/`）

- [直接流式打开与尾部快速保存](storage/direct-storage-2026-11-26.md)
- [恢复记录只在离开应用时写入](storage/pause-only-recovery-2026-11-23.md)
- [PDF 单份存储与便携导出](storage/pdf-single-copy-2026-11-05.md)
- [引用式 PDF 原件缺失的重新关联](storage/pdf-relink-2026-11-05.md)
- [Zotero 文献库：浏览并打开为批注笔记](storage/zotero-library-2026-11-26.md)

## 显示与渲染（`rendering/`）

- [退出 PDF 分屏后的实时笔迹](rendering/split-wet-ink-2026-11-04.md)
- [无限画布退出左右分屏右侧黑屏](rendering/canvas-split-black-2026-11-07.md)
- [无限画布侧栏黑块与图层闪烁修复](rendering/canvas-flicker-fix-2026-11-08.md)
- [进入无限画布时的黑屏闪烁](rendering/canvas-open-flash-2026-11-08.md)
- [PDF 擦除后再次落笔出现固定残影](rendering/pdf-erased-ink-2026-12-12.md)

## AI（`ai/`）

- [多模型供应商](ai/ai-providers-2026-11-05.md)
- [AI 读取 PDF 原生工具调用](ai/ai-pdf-native-tools-2026-11-06.md)
- [AI 回答 LaTeX 公式排版](ai/ai-math-2026-11-06.md)
- [不支持思考参数的模型自动降级](ai/ai-thinking-fallback-2026-11-07.md)
- [OpenAI 官方接口参数与报错处理](ai/ai-openai-http400-2026-11-07.md)
- [新建笔记「用 AI 生成」应用内生成](ai/ai-template-generation-2026-11-07.md)

## 界面（`ui/`）

- [黑白层级与字号、间距规范](ui/ui-monochrome-tokens-2026-11-03.md)

## iPadOS（`process/`）

- [iPadOS 移植方案](process/ipados-migration-plan-2026-11-23.md)
- [iPadOS Apple Pencil 输入契约](process/ipados-pencil-input-contract-2026-11-23.md)
- [iPad 存储改为直接读写，并合入主线](process/ipados-direct-storage-2026-11-27.md)
