# 远古之魂 · 构建与发布

安装 Java 21、Git、PowerShell 7.2 或更新版本。正式发布还需要 GitHub CLI，使用已获仓库写入权限的账号执行 `gh auth login`。在工程根目录运行下列命令。

## 构建安装包

```powershell
.\gradlew.bat build
.\scripts\test_release.ps1
```

Linux 和 macOS 使用 `./gradlew build` 和 `pwsh ./scripts/test_release.ps1`。Gradle 在每次构建正式 JAR 时加入两份文件。任一文件缺失或为空，打包会失败。

| 来源 | JAR 路径 | 适用范围 |
| --- | --- | --- |
| [LICENSE](../LICENSE) | `META-INF/LICENSE.txt` | 项目有限使用许可，保留所有权利 |
| [TEMPLATE_LICENSE.txt](../TEMPLATE_LICENSE.txt) | `META-INF/TEMPLATE_LICENSE.txt` | NeoForged 提供的原始模板 |

0.55.2 已发布的 JAR 保留原始校验值，许可见[该版附件](https://github.com/fuyumiyahorou/the-ancient-souls/releases/download/v0.55.2/LICENSE.txt)。本次调整之后重新构建的包会包含两份声明，勿用同版本的新构建覆盖已发布的附件。

## 准备新版本

1. 在 `gradle.properties` 递增 `mod_version`，采用三段式版本号。保留 `mod_license=All Rights Reserved`。
2. 编写 `docs/RELEASE-版本号.md`，同步 README 中的版本、变动和手册链接。如有新版材料手册，命名为 `docs/MATERIALS-版本号.md`。核对要公开的源码、资源、配图和文档。
3. 从 Git 仓库运行预演。它读取本机的 `origin/main`，构建正式 JAR，核对许可、版本和附件，在 `build/github_release/` 下生成独立目录，显示将要同步的文件差异。可选的 `-Offline` 仅控制 Gradle 的依赖解析。

```powershell
.\scripts\publish_mod.ps1 -Offline
```

## 一次发布

```powershell
.\scripts\publish_mod.ps1 -Publish
```

只有正式发布命令会写入 GitHub。普通构建、试玩、服务器部署和本地预演均不会对外发布。发布使用项目的 HTTPS 远端 `https://github.com/fuyumiyahorou/the-ancient-souls.git`。

- 对同一份 JAR 逐个运行 `neo_test_versions` 指定的隔离服加载探针。检查文件在构建期间是否发生变化。
- 以公开的 `origin/main` 为父提交，使用临时 Git 索引同步精简源码、资源、构建文件、许可、当前文档及手册配图。保留本地开发分支、索引和未提交的改动。新增加的构建工具或新文件类型需要检查 `scripts/release_snapshot.ps1` 的收录范围。
- 快进更新公开仓库的 `main`，为同一提交创建 `v版本号` 的 Release 草稿。发行说明自动附上许可、下载和对应版本仓库链接。
- 附件包含正式 JAR、由 JAR 内许可原样提取的 `LICENSE.txt`、可选材料手册，以及覆盖这些附件的 `SHA256SUMS.txt`。核对附件名称、大小、摘要、正文和版本指向后发布，再回读正式 Release。GitHub 自动提供的源码归档不计入这份校验清单。

## 中断与恢复

如果远程主分支已更新，先用 `git fetch origin` 查看并合入需要保留的上游改动。发布中断时，先查看命令输出以及 [Releases](https://github.com/fuyumiyahorou/the-ancient-souls/releases) 中的草稿和标签。源码推送和 Release 创建分步执行，后一步失败时前一步可能已生效。

保持版本、源码和构建环境一致，重新运行正式发布命令。相同提交及内容的本人草稿可补传缺失附件。已发布的版本、冲突标签或不一致的附件不会被强行覆盖。如发现已正式发布，请核对版本和摘要后再决定是否需要修订版本号。

[返回玩家手册](../README.md)
