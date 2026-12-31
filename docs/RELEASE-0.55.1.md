# 0.55.1 · 统一 NeoForge 安装包

本版沿用 0.55.0 的玩法和存档格式。Minecraft Java 1.21.1、Java 21，客户端和服务器都使用 `the_ancient_souls-0.55.1.jar`。移出旧版或旧兼容包后安装同一份文件。多人游戏请两端同步更新。

## 构建与验证

`gradle.properties` 中的 `neo_version=21.1.264` 同时决定编译依赖和正式包元数据的最低版本。Minecraft 仍限定为 `[1.21.1]`。NeoForge 依赖声明采用 `[21.1.264,)`。已验证版本单独列在 `neo_test_versions`，其他补丁版本尚未验证。

在项目根目录用 PowerShell 构建一次，随后在多个隔离的 GameTest 服务端验证同一份 JAR。已缓存依赖时可给 Gradle 加上 `--offline`。此操作只使用本机临时测试目录。

```powershell
$ErrorActionPreference = 'Stop'
. ./scripts/mod_artifact.ps1
$project = Get-ModProject -ProjectRoot (Get-Location).Path
$jar = Build-ModArtifact -Project $project
$hash = (Get-FileHash -LiteralPath $jar).Hash
$versions = (Get-Content gradle.properties | Where-Object { $_ -match '^neo_test_versions=' }) -replace '^neo_test_versions=', ''
foreach ($neo in $versions.Split(',')) {
    & .\gradlew.bat --no-configuration-cache -I scripts/deployment_probe/verify_load.gradle "-Pprobe_neo_version=$neo" runGameTestServer
    if ($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath $jar).Hash -ne $hash) {
        throw "加载失败或文件发生变化 $neo"
    }
}
```

也可使用 `.\scripts\deploy_mod.ps1 -Action Build -VerifyLoad -TargetNeoForgeVersion 21.1.268` 单独核验指定运行环境。脚本会在本机重新构建同一份基线安装包。部署和回滚仍须匹配实际目标，详见[部署说明](remote_deployment.md)。

## 定向验证记录

| NeoForge | 独立服务端加载 | 隐藏客户端进入世界与菜单交互 |
| --- | --- | --- |
| 21.1.264 | 通过 | 通过 |
| 21.1.268 | 通过 | 通过 |
| 21.1.269 | 通过 | 通过 |

以上六次检查使用同一文件，SHA-256 为 `c32e704cd55723b4e81e757f1127e445699d0ea4092b0e7dac3249db18311f79`。24 项离线事务测试通过，覆盖重复部署、阶段文件校验、失败恢复与旧版专用包回滚。

客户端使用隐藏窗口及临时存档，检查物品拿放、背包与腰带快移、重新打开和装备槽交互。隔离服务端核对实际加载路径、NeoForge 与模组版本、物品和实体注册。未使用正式服务器、个人存档或原有 PCL 模组组合，未进行不同加载器版本之间的真人联机测试。
