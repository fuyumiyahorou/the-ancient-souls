# 远古之魂服务端部署

本项目使用系统 OpenSSH 的 SFTP，通过本地 SSH 别名 `mc_fuyumiya` 连接 Akiracloud 的 Pterodactyl 文件服务。服务器启停由面板管理。脚本没有远程 Shell、控制台或面板权限，不会改动世界、服务端配置或其他模组。

## 常用操作

在工程根目录使用 Windows 上的 PowerShell 7.2 或更高版本（`pwsh`），本次验证环境为 PowerShell 7.7、JDK 21。请先在本机配置可供批处理使用的 SSH Key，核对主机指纹并通过 `sftp mc_fuyumiya` 确认连接。脚本开启严格主机密钥检查，遇到未知或变化的主机密钥会中止。凭据和主机配置始终由系统 OpenSSH 管理。

```powershell
# 默认只读，查看服务端版本、历史日志状态及 /mods 文件名
$inspection = & .\scripts\deploy_mod.ps1
$inspection.Server
$inspection.FilesBefore

# 本地构建、在独立的 GameTest 服务端核验正式包，随后只读预演
$plan = & .\scripts\deploy_mod.ps1 -Action Plan -VerifyLoad
$plan | Format-List
$plan.Installed

# 在面板确认服务器已完全停止后执行，发布内容必须与预演哈希一致
$release = & .\scripts\deploy_mod.ps1 -Action Deploy -ServerStopped -ExpectedSha256 $plan.Sha256
$release.Transaction | Format-List

# 由服主在面板启动后，再检查新一轮日志
& .\scripts\deploy_mod.ps1 -Action Logs
& .\scripts\deploy_mod.ps1 -Action Logs -LogName debug.log
```

- 只想本地构建时使用 `-Action Build`。在 Build、Plan 或 Deploy 上加 `-VerifyLoad` 即可运行一次独立测试，核对目标 NeoForge、模组版本、实际 JAR 路径、一个物品和一个实体的注册。该操作不使用远端存档，也不启动客户端。结果路径见 `ProbeLog`。
- 如果已在面板确认完全停服，可以直接使用 `./scripts/deploy_mod.ps1 -Action Deploy -ServerStopped -VerifyLoad`。每次部署都会重新执行 Gradle。若依赖已经缓存，可加 `-Offline` 让 Gradle 离线运行。远端检查和部署仍会连接 SFTP。
- Plan 会将现有项目 JAR 下载到独立预演目录，按内容检查身份、版本和 SHA-256。`WouldChange` 表示当前部署是否会更换文件。预演不会建立远程目录或写入远端。实际发布会重新检查现场、另存备份。
- 自 0.55.1 起，Minecraft 1.21.1 的正式包统一按 NeoForge 21.1.264 编译，输出到 `build/libs/`。支持的验证目标列在 `gradle.properties` 的 `neo_test_versions` 中。`-TargetNeoForgeVersion` 默认 21.1.264，指定 21.1.268 或 21.1.269 时只切换加载验证环境、服务器版本检查和事务记录。所有目标使用相同 JAR。预演、部署和回滚保持同一目标，恢复历史备份时使用当时记录的目标。
- 在不访问服务器的情况下验证全部目标，参见[单包验证步骤](RELEASE-0.55.1.md)。探针运行在 `build/deployment_probe/<版本>/`，直接加载 `build/libs/` 的成品。旧目录 `build/deployment/<版本>/libs/` 和 `dist/21.1.264/` 中的历史产物仅供旧版回溯。
- 脚本读取 `/unix_args.txt`，交叉核对 `/logs/latest.log`。无法从启动参数确定版本、日志冲突、NeoForge 分支不符或低于最低要求、已知 Java 低于 21 均会阻止发布。日志缺失时仅依赖明确的启动参数，结果中列出未确认项。首次部署观察到服务端 Java 21.0.9。
- `LastState` 仅表示日志记录到的最后状态。即使显示 Stopped，也需要在面板核实并显式传入 `-ServerStopped`。发布或回滚过程中请保持停服，避免其他管理员或自动任务同时写入。脚本的本机文件锁无法阻止其他机器修改远端。

## 备份与恢复

运行记录默认保存在工程同级的 `server_artifacts/<别名>/<时间_动作_随机标识>/`。保管好这些文件，尤其是可能包含玩家信息的原始日志。不要把备份目录加入源码包。

1. 正式构建根据 Gradle 的 `:jar` 输出和工程版本定位文件，核对入口注解、模组 ID、依赖和资源，排除源码包、文档包和测试内容。发布目录中保留本次正式 JAR 的副本。
2. 只有 Deploy 在确认停服后可按需创建 `/mods`。脚本仅管理通过文件名和内容双重核验的 `the_ancient_souls-版本.jar`。为识别改名的重复包，发布、预演和恢复也会只读下载其他 JAR 到临时文件，检查后删除本地临时副本。发现身份不明的候选包、同 ID 的改名包或无法检查的包时会中断，保留远端原文件。
3. `backup/` 保存此前所有本项目 JAR、`manifest.json` 和 `manifest.sha256`。首次安装的 `Before` 是空数组。先上传唯一的 `.part`，回读计算 SHA-256，再将旧文件重命名为 `.old` 并复核，最后启用新包。激活后重新检查数量和哈希，成功后清理本次旧暂存件。重复部署相同内容只做备份与核验。
4. 切换失败会按逆序撤销并核对原文件。遇到 `Rollback NOT confirmed` 或清理警告时请继续停服，保留原备份和对应事务的 `.old`、`.part`，核对清单及现场。恢复连接后可用下列命令回滚。其他事务的暂存件不会自动清除。

```powershell
# 若已关闭上次终端，将此变量设为那次发布输出的 backup 目录绝对路径
$backup = $release.Transaction.Directory
$restore = & .\scripts\deploy_mod.ps1 -Action Rollback -ServerStopped -BackupDirectory $backup
$restore.Transaction | Format-List
```

恢复会校验清单、别名、版本、备份文件及远端现状，再单独备份当前版本。发现不属于这次事务的变化会拒绝覆盖。恢复到首次安装前会移除本项目包。恢复到多版本旧现场会还原当时的全部版本。清单哈希用于检测意外损坏，不能防止本地文件和校验值同时被改写。**回滚仅恢复模组文件，不恢复世界数据。** 已启动过新版本的世界降级前应单独评估存档兼容性。

## 日志与定向验证

`Logs` 支持 `latest.log` 和 `debug.log`，返回 `LogPath`、版本、历史状态、错误与警告数、卡顿、存档保存和认证模式等信息，识别常见加载、依赖、Mixin、内存及网络异常。日志未提供证据的项目可能为空。首次安装前的日志显示离线认证，未能确认白名单状态。开放访问前请核实身份验证和访问控制。

```powershell
# 仅在本地临时目录模拟传输错误、断线与恢复
& .\scripts\test_mod_transaction.ps1
```

本地加载检查和远程文件校验都不能代替真实开服及玩家连接验证。脚本不会自动启动服务器。
