# 0.3 安装说明

将 `dist/AE-Window-Fix-0.3.0-experimental-GTL1.4.5.5.jar` 复制到目标实例的 `mods/`。关闭游戏后编辑 `config/aewindowfix.properties`，修改后必须重启游戏或服务器。

首次启动会生成默认配置。出现 `matched GTLCore 1.2.3.4 and CGSE 0.5.0` 表示九个目标类通过 SHA-256 兼容性检查。出现 `missing or unsupported ... skipping all mixins` 表示补丁保持原生调度，不应继续归因于补丁行为。

默认打开前瞻和单项等待提示修正。要做 A/B 对照，可把 `enabled=false` 写入配置。`trace=true` 只建议短时间测试使用，日志会记录作业标识、检查次数、提前接单数、重试、扫描耗时和 tick 样本，不记录存档路径、计划内容或玩家信息。

回退时关闭游戏并移除 JAR。补丁不写入自定义存档数据，原生 GTL 的保存格式保持不变。
