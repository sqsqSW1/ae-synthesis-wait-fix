# AE 合成等待修复 · GTL 1.4.5.5

这个项目为 GregTech Leisure 的超限演算阵列提供只读调度诊断，以及针对 CGSE `JIT_GRAPH` 的实验性调度补丁。CurseForge 整合包仍为 **0.2.0**。最新[实验版 0.7.0 与各版独立 JAR](https://github.com/sqsqSW1/ae-synthesis-wait-fix/releases/tag/v0.7.0)  增加停滞复查、重复步骤原料预留和按批量分档的回料估时，见 [安装、测试和限制](docs/v0.7.0.md)。上个版本见 [0.6.0 说明](docs/v0.6.0.md)。

## 下载和安装

**独立实验版** 先备份存档，移出旧版，仅选一个修复 JAR。0.3 至 0.7 各自的构建目录和测试说明均保留。实验结果不能保证每个订单都更快。

### 0.2.0 整合包与诊断工具

- **新装整合包**。在 [GitHub Release](https://github.com/sqsqSW1/ae-synthesis-wait-fix/releases/tag/v0.2.0) 下载 `GTL-1.4.5.5-AE-Window-Fix-0.2.0-CurseForge.zip`，在 CurseForge 使用「导入」创建实例。安装器按清单下载依赖。导入后启动实例，新建世界或按需导入自己的存档。这个发行包以 [GTL 1.4.5.5 官方发行文件](https://www.curseforge.com/minecraft/modpacks/gregtech-leisure/files/10304361) 为基础，已预装修复和诊断模组。
- **已有 GTL 1.4.5.5**。退出游戏后，将 Release 的 `AE-Window-Fix-0.2.0-experimental-GTL1.4.5.5.jar` 放进实例的 `mods` 目录。先移出旧版 AE Window Fix，诊断模组可以一起安装。多人环境的调度以服务端实例为准。
- **只观察调度**。安装 `AE-Dispatch-Diagnostics-0.1.0-GTL1.4.5.5.jar` 即可。日志位于实例的 `logs/ae-dispatch/`。提交问题时请提供卡住前后的日志片段，检查片段内是否含用户名、坐标等信息。
- Release 的 `SHA256SUMS.txt` 提供下载校验值。GitHub 自动附带的 Source code ZIP 是源码快照，整合包导入请选上面的 CurseForge ZIP。

目标环境为 Minecraft 1.20.1、Forge 47.4.16、Java 17、GTLCore 1.2.3.4（内置 CGSE 0.5.0）和 AE2 Forge 15.4.10。整合包版权和许可见压缩包内的上游许可及依赖项目。仓库根目录的 MIT 许可适用于本项目源码。

## 调度行为

当前队列等待材料时，补丁尝试让紧邻的后续区间先发配原料充足的批次。0.2.0 对共享的普通消耗材料按实际数量预留，工具和配置物品继续按独占资源处理。机器容量、接单、扣料、回料仍由 CGSE 执行。0.2.0 扫描遇到受阻节点会停下，候选配方需要支持整批输入检查。机器没有实际配方、环境不满足或产物没有回网时，相关依赖仍会等待。

0.1.0 已在游戏内观测到后续区间提前发配。0.2.0 已在本地 CGSE 引擎上通过共享材料、库存差一单位、部分接单、拒单重试和诊断注入的对照验证。大型订单的整体耗时和跨重载行为仍需实机验证。

## 源码及本地构建

| 目录 | 内容 |
| --- | --- |
| [docs](docs/) | 原始问题分析 |
| [ae-dispatch-diagnostics](ae-dispatch-diagnostics/) | 只读诊断模组及测试 |
| [ae-window-fix](ae-window-fix/) | 0.1.0 历史源码及测试 |
| [ae-window-fix-0.2](ae-window-fix-0.2/) | 0.2.0 源码及测试 |
| [ae-window-fix-0.3](ae-window-fix-0.3/) | 0.3.0 跨区间调度及对照测试 |
| [ae-window-fix-0.4](ae-window-fix-0.4/) | 0.4.0 长队列与重复加工组测试 |
| [ae-window-fix-0.5](ae-window-fix-0.5/) | 0.5.0 分批发配、配置共享和调度开销对照 |
| [ae-window-fix-0.6](ae-window-fix-0.6/) | 0.6.0 分段扫描、缺料唤醒及回料历史 |

使用 Python 3 和 JDK 17。在已安装并下载好依赖的 Forge 实例上构建。脚本默认向实例上两级的 `libraries` 查找 Forge 依赖，也可通过 `--libraries` 指定实际目录。

```powershell
Set-Location ae-window-fix-0.2
python -X utf8 build.py "PATH_TO_GTL_INSTANCE" --jdk "PATH_TO_JDK_17" --libraries "PATH_TO_LIBRARIES" --test
```

产物在子项目的 `dist/` 中。如需运行两个模组同时注入的离线测试，先构建同仓库中的诊断模组。
