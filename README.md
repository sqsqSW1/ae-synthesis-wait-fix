# AE 合成等待修复 · GTL 1.4.5.5

这个项目为 GregTech Leisure 的超限演算阵列提供调度诊断和针对 CGSE `JIT_GRAPH` 的实验性调度补丁。仓库保留 0.1.0、0.2.0 历史实现，并新增可独立构建和验证的 `ae-window-fix-0.3`。

## 当前内容

- `docs/` 保留原始问题分析，并补充 0.3 的安装、验证和证据边界
- `ae-dispatch-diagnostics/` 是只读诊断模组及测试
- `ae-window-fix/` 是 0.1.0 历史源码及测试
- `ae-window-fix-0.2/` 是 0.2.0 源码及测试
- `ae-window-fix-0.3/` 是本次新增的可编辑 Java 源码、构建脚本、测试、Forge 验证工具和实验性 JAR

## 直接使用 0.3

目标环境是 Minecraft 1.20.1、Forge 47.4.16、GTLCore 1.2.3.4、AE2 15.4.10 和 CGSE 0.5.0。

1. 备份实例和存档，关闭游戏。
2. 将 [`AE-Window-Fix-0.3.0-experimental-GTL1.4.5.5.jar`](ae-window-fix-0.3/dist/AE-Window-Fix-0.3.0-experimental-GTL1.4.5.5.jar) 放入实例的 `mods/`。
3. 启动一次并退出。修改 `config/aewindowfix.properties` 后必须重启游戏或服务器。
4. 出现异常时删除该 JAR，或把 `enabled=false` 设为原生调度器模式。

JAR 的 SHA-256 在同目录的 `.sha256` 文件中。补丁只在九个目标类的 SHA-256 与该版本完全一致时注入。其他 GTLCore、CGSE 或混淆版本会跳过所有 mixin。

已有 0.2 版本使用者仍可从 [v0.2.0 Release](https://github.com/sqsqSW1/ae-synthesis-wait-fix/releases/tag/v0.2.0) 下载原整合包和 0.2.0 JAR。0.3 是独立的实验版本，不能与旧版修复 JAR 同时放入 `mods/`。

## 修复范围

补丁在原生队列空闲时，对已证明不会占用前序输入、配置输入、催化剂、循环种子、工具返还和共享预留的后续叶子做有限前瞻。它保留 CGSE 对物理库存扣除、供应器容量、接收、拒绝、返还、结算、暂停和读档的处理。

它还修正了 GUI 把整笔订单的 `WAIT_INPUT` 错映射到每个物品的问题。该提示修正只隐藏已确认有库存的单项，缺料、外部等待、输出在途和暂停状态继续由 GTLCore 提供。

## 配置

默认配置在 `ae-window-fix-0.3/src/main/resources/aewindowfix-default.properties`。

- `enabled` 总开关，默认 `true`
- `nodesPerTick` 每个作业每 tick 的前瞻节点上限
- `jobMicros` 单作业额外扫描预算
- `serverMicros` 全服务器线程共享预算
- `maxDistance` 前瞻距离和有界重试记录上限
- `preferLong` 用已测输出耗时对候选排序
- `itemHints` 启用单项等待提示修正
- `trace` 输出有限的作业指标，默认 `false`

## 验证

可复现命令和证据边界见 [`docs/verification-0.3.md`](docs/verification-0.3.md)。验证包括离线库存账本、随机订单、前序预留、循环催化剂、工具返还、拒绝、暂停、取消、读档、接近 `Long.MAX_VALUE` 的输出容量、真实 Forge GAME 层 mixin 变换和 GTL `GraphJobCodec` 压缩 NBT 读写。

受控的 145871 mB 焊料案例中，补丁提前发出 2 台电动机，原生调度器提前发出 0 台。补料后两组都完成 3 台并交付 1 件目标。受控的 682 根烈焰棒案例中，补丁提前发出 42 次烈焰粉，少 1 根时提前发出 41 次，并始终保留另一条配方需要的 640 根。

这些是合成引擎模拟和 Forge 预启动验证，不是朋友存档中的实际生产速度承诺。朋友提供的 `D:\qq\GTL 1.4.5.5.zip` 含 `空岛01` 存档，但阵列实体的 `TransfiniteCraftingCpus` 已为空，无法从该压缩包恢复当时那笔在途订单。未改动该压缩包、原实例或正式存档。

## 源码及本地构建

0.3 使用 Python 3.10+ 和 JDK 17。在 `ae-window-fix-0.3` 目录执行：

```powershell
Set-Location ae-window-fix-0.3
python -X utf8 build.py --core <gtlcore-1.2.3.4.jar> --libraries <PATH_TO_LIBRARIES> --test --cases 2000 --upstream <pinned-upstream-tests>
```

产物在 `ae-window-fix-0.3/dist/`。0.2 的原有构建脚本和命令仍保留在 `ae-window-fix-0.2/`。

## 许可

MIT。第三方 Minecraft、Forge、AE2、GTLCore 和 CGSE 文件不随本项目分发。
