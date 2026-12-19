# AE 合成等待问题（GTL 1.4.5.5）

针对 GTL 1.4.5.5（Minecraft 1.20.1 / Forge 47.4.16 / GTLCore 1.2.3.4 / AE2 15.4.10）中「超限演算阵列」GRAPH/JIT 合成订单出现等待的问题的分析、诊断与实验性修复。

| 目录 | 说明 |
|---|---|
| [docs/](docs/) | 问题分析报告 |
| [ae-dispatch-diagnostics/](ae-dispatch-diagnostics/) | 只读诊断模组 0.1.0：记录调度、缺料、限流、预检与推送结果，附实机测试数据 |
| [ae-window-fix/](ae-window-fix/) | 实验性修复 0.1.0（窗口开放） |
| [ae-window-fix-0.2/](ae-window-fix-0.2/) | 实验性修复 0.2.0（改进版） |

各目录含源码、uild.py、dist/ 下的 JAR 及验证记录。修复模组为实验性质，使用前请备份存档；不含游戏本体或第三方 JAR（uild/ 已排除）。

许可：MIT。
