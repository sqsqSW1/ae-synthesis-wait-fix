# 0.3 验证记录

## 版本和来源

验证目标为 Minecraft 1.20.1、Forge 47.4.16、GTLCore 1.2.3.4、AE2 15.4.10 和内置 CGSE 0.5.0。GTLCore 和 CGSE JAR 只从本地整合包提取用于编译和测试，未放入发布目录。

## 可复现命令

在 `ae-window-fix-0.3` 目录执行，Windows PowerShell 需要把 JDK 17 放在 PATH 前面。

```powershell
$env:PATH="$env:APPDATA\.minecraft\runtime\java-runtime-gamma\bin;$env:PATH"
py -3 -u build.py --core <gtlcore-1.2.3.4.jar> --libraries D:\.minecraft\libraries --test --cases 2000 --upstream <pinned-upstream-tests>
```

`tools/test_compare.py` 覆盖日志解析、gzip、重复片段、暂停片段、CSV 导出和路径覆盖保护。`tools/compare.py` 只把 `COMPLETED` 且未暂停、未读档的片段放入中位数对照。

## 结果摘要

- 离线基线、补丁和禁用模式均通过原有 21 个场景
- 补丁模式通过 15 个安全场景，覆盖累计预留、循环种子、工具返还、输出上限、供应器重入和 682/681 根烈焰棒
- 每种模式随机订单 2000 次，独立物理库存账本不匹配为 0
- 472 个阻塞窗口之后的独立 42 次配方，补丁提前发出 42 次，基线提前发出 0 次
- 两条受控并行链在虚拟 tick 模拟中由 700 tick 变为 400 tick。这是调度模型结果，不是实际服务器速度测量
- 固定到 CGSE 0.5.0 公开源码提交 `f8c7994` 的 28 个上游测试在基线和补丁模式均通过
- 真实 Forge GAME 层加载 71 个官方 GTL 模组时，启用、配置关闭、JVM 关闭、配置损坏和不兼容目标类五种模式均通过
- 使用朋友提供的 78 个模组包时，启用和完全移除补丁的模式均通过，额外的 Fusion、GTL Additions、GTL HUD、GTL Jade、SGJourney、AE Wireless 和 IMBlocker 没有改变兼容性检查
- 真实 GTL `GraphJobCodec` 保存压缩 NBT 后，在无补丁进程中恢复了 2 台已投料电动机，并只补发剩余 1 台，目标、返还物和未结算数均为 0

## 证据边界

朋友提供的 `D:\qq\GTL 1.4.5.5.zip` 校验为完整 ZIP，包含 `空岛01`。其中阵列方块实体的 `TransfiniteCraftingCpus` 列表为空，无法恢复报告中的历史在途订单。扫描到的存档库存不能证明历史快照中的持有量，也没有在该压缩包或原正式实例上执行补丁。

报告中的“682 根烈焰棒”和“145872/145871 mB 焊料”已用同一调度合同在独立测试中重建，用于验证预留和部分批次逻辑。实际供应器速度、机器并行、TPS/MSPT、输出容量和全部配方返还合同仍需在存档副本中做 A/B 测试。
