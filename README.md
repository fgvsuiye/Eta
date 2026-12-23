# Eta-L

**原项目：[Mangi-11/Eta](https://github.com/Mangi-11/Eta) · 原作者：[蛮吉（Mangi-11）](https://github.com/Mangi-11) · [上游中文 README](https://github.com/Mangi-11/Eta/blob/main/README.md) · [English](https://github.com/Mangi-11/Eta/blob/main/README_EN.md)**

Eta-L 是 [fgvsuiye](https://github.com/fgvsuiye) 维护的非官方 Android 分支。系统级 Agent、设备接口、虚拟屏、终端、记忆、Skills 和 MCP 都来自 Eta。这里仅说明定制部分，基础功能与配置请看上游文档。

## 相比原版，日常使用有什么不同？

| 场景 | Eta-L 的变化 |
| --- | --- |
| 与原版共存 | 使用独立应用 ID `io.github.mangi.eta.l`，与原版分开保存设置、会话和 Skills。 |
| 管理模型能用的工具 | 顶栏可切换纯聊天与工具配置；提示词工作台支持预设、差异预览、工具分组和白名单。请求快照可检查实际发送的提示词与工具列表。 |
| 先谈需求再执行 | 内置 Grilling 需求访谈。说“先问清楚”后，相关问题合并为选项卡，确认前限制写入操作；可中途退出。 |
| 翻查长会话 | 支持会话内搜索、跳转、原位选字、引用、继续生成和独立朗读控制；会话列表支持多选删除。 |
| 查看执行进度 | 调整玻璃背景、消息时间戳与长按菜单，用带柔光动效的细进度条显示多步骤任务。支持 Mermaid 图表预览。 |
| 连接 GitHub | 集成设备码登录、账号管理与 GitHub MCP 配置。 |
| 应用运行时透视 | 增加 Root 环境下的连接自检和标准／高级档位。标准档提供视图树与已加载列表，高级档增加对象检查与实例检索。 |

## 代码来源与致谢

下表区分直接移植、适配和设计参考。各分支作者的工作不归 Eta-L 原创。

| 作者 | 仓库或贡献 | 在本分支中的用途 |
| --- | --- | --- |
| **[蛮吉 · Mangi-11](https://github.com/Mangi-11)** | **[Mangi-11/Eta](https://github.com/Mangi-11/Eta)** | **原项目、核心架构及本分支的上游** |
| [Mcool · Oo0520](https://github.com/Oo0520) | [Eta-por](https://github.com/Oo0520/Eta-por) | 提示词工作台、工具边界、请求快照与 GitHub 连接 |
| [Time-IU](https://github.com/Time-IU) | [Time-IU/Eta](https://github.com/Time-IU/Eta) | 会话搜索、消息操作、朗读工具条与顶栏交互 |
| [First Encounter · y2485871697](https://github.com/y2485871697) | [y2485871697/Eta · 问答模块](https://github.com/y2485871697/Eta/tree/b0bc031191648556d567dfeb25cd1393f2510f26/app/src/main/kotlin/io/github/mangi/eta/agent/question) | 互动问答数据模型与编解码参考 |
| [XuQing · ZhengNan-dev](https://github.com/ZhengNan-dev) | [eta-flat](https://github.com/ZhengNan-dev/eta-flat) | 时间戳、部分界面组件及运行时透视体验参考 |
| [soilllak](https://github.com/soilllak) | [eta-flat PR #6](https://github.com/ZhengNan-dev/eta-flat/pull/6) | 早期透视移植与提示词设置参考。该版本提及的 `Eta-v4.0.1-mod` 暂未查到独立作者与原始仓库。 |
| [MicroBlock · std-microblock](https://github.com/std-microblock) 及贡献者 | [artseek](https://github.com/std-microblock/artseek) | 早期原生实现；保留 [本地改动说明](third_party/artseek/FORK_CHANGES.md) 和 [MIT 许可](third_party/artseek/LICENSE) |
| [MapleAutumn · FengQiuFQ](https://github.com/FengQiuFQ) | [Maple_Code](https://github.com/FengQiuFQ/Maple_Code) | 连接自检与输出控制设计参考 |
| [Mermaid 团队](https://github.com/mermaid-js) | [Mermaid](https://github.com/mermaid-js/mermaid) | 图表渲染 |
| [fgvsuiye](https://github.com/fgvsuiye) | [Eta-L](https://github.com/fgvsuiye/Eta) | 延续原 Eta-custom 的定制工作，负责跨分支整合与维护 |

**原生组件来源：** 当前 `libeta_inspect.so` 来自 Eta Flat `4.6.0-coexist` 安装包，未确认有对应的公开源码。`third_party/artseek` 是早期方案，不是该二进制的对应源码。

## 维护方式

本次以 [Eta 4.0.2 · 043e9e95](https://github.com/Mangi-11/Eta/commit/043e9e95571525499cc735f75f8da79133a8d10b) 为基线，合入 Eta-L 的定制改动。后续仅手动同步上游，冲突部分优先采用上游实现。本仓库不配置自动同步或自动打包工作流。源码更新不代表已通过构建或实机验证。

保留上游 [GPL-3.0 许可证](LICENSE) 和 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。第三方组件的许可与版权归各自权利人所有。
